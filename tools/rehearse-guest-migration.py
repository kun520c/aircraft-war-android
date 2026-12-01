#!/usr/bin/env python3
"""在全新 MySQL 容器内演练游客库升级与切回，可先用 V4 JAR 写入迁移样本。"""
import argparse
from contextlib import contextmanager
import hashlib
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import tempfile
import time
from urllib.error import HTTPError, URLError
from urllib.request import Request, build_opener, ProxyHandler
from uuid import UUID, uuid4

HTTP = build_opener(ProxyHandler({}))
SCORE_ROWS = """SELECT id, player_id, mode, match_id, difficulty, score, finished_at,
    leaderboard_eligible, coop_slot, outcome, reason, final_tick, boss_damage, boss_killer
    FROM match_score ORDER BY id"""
MIGRATIONS = "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank"


def request(port, path, body=None, token=None, expected=200):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    data = None if body is None else json.dumps(body).encode()
    req = Request(f"http://127.0.0.1:{port}{path}", data=data, headers=headers)
    try:
        with HTTP.open(req, timeout=5) as response:
            status, content = response.status, response.read()
    except HTTPError as error:
        status, content = error.code, error.read()
    assert status == expected, (path, status, expected)
    return json.loads(content) if content else None


class Trial:
    def __init__(self, container, db_port, password, directory):
        self.container = container
        self.db_port = db_port
        self.password = password
        self.directory = directory

    def database(self, *cmd, data=None):
        env = {**os.environ, "MYSQL_PWD": self.password}
        return subprocess.run(["docker", "exec", "-i", "-e", "MYSQL_PWD", self.container, *cmd],
                              input=data, stdout=subprocess.PIPE, stderr=subprocess.PIPE, check=True, env=env).stdout

    def sql(self, db, query):
        return self.database("mysql", "-uroot", "--default-character-set=utf8mb4", "-NB", db, data=query.encode())

    @contextmanager
    def server(self, jar, db, label):
        assert db in ("old_game", "new_game")
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            port = sock.getsockname()[1]
        # 子进程只从本次随机映射取得数据库地址；不继承 Spring、Flyway 或业务库环境变量。
        url = f"jdbc:mysql://127.0.0.1:{self.db_port}/{db}?allowPublicKeyRetrieval=true&useSSL=false"
        env = {"PATH": os.environ["PATH"], "LANG": "en_US.UTF-8", "SERVER_ADDRESS": "127.0.0.1",
               "SERVER_PORT": str(port)}
        if db == "old_game":
            env.update(ACCOUNT_DB_URL=url, ACCOUNT_DB_USERNAME="root", ACCOUNT_DB_PASSWORD=self.password,
                       ACCOUNT_DB_MIGRATION_USERNAME="root", ACCOUNT_DB_MIGRATION_PASSWORD=self.password)
        else:
            env.update(GAME_DB_URL=url, GAME_DB_USERNAME="root", GAME_DB_PASSWORD=self.password)
        with (self.directory / (label + ".log")).open("wb") as log:
            process = subprocess.Popen(["java", "-jar", str(jar)], cwd=self.directory, env=env,
                                       stdout=log, stderr=subprocess.STDOUT)
            try:
                for _ in range(240):
                    if process.poll() is not None:
                        raise RuntimeError(label + " failed to start")
                    try:
                        if request(port, "/actuator/health")["status"] == "UP":
                            break
                    except (URLError, AssertionError, TimeoutError):
                        pass
                    time.sleep(0.25)
                else:
                    raise RuntimeError(label + " did not become healthy")
                yield port
            finally:
                process.terminate()
                try:
                    process.wait(timeout=10)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()


def rehearse(trial, old, new, v4=None):
    for _ in range(120):
        try:
            trial.sql("mysql", "SELECT 1")
            break
        except subprocess.CalledProcessError:
            time.sleep(.5)
    trial.sql("mysql", "CREATE DATABASE old_game; CREATE DATABASE new_game;")
    password = "Test_" + secrets.token_hex(18)
    finished = int(time.time() * 1000) - 1000
    solo = {"clientMatchId": "before-switch", "difficulty": "MEDIUM", "score": 42, "finishedAtMs": finished}
    with trial.server(old, "old_game", "old-before") as port:
        ids = []
        for username in ("legacy_a", "legacy_b"):
            account = request(port, "/api/v1/auth/register",
                              {"username": username, "password": password, "nickname": "旧飞行员"}, expected=201)
            ids.append(str(UUID(account["playerId"])))
        access = request(port, "/api/v1/auth/login", {"username": "legacy_a", "password": password})["accessToken"]
        request(port, "/api/v1/scores/solo", solo, access, 201)
    # 旧服务已停写。补入成对历史 COOP、贡献值和不公开成绩。
    match = str(uuid4())
    for seat, player in enumerate(ids, 1):
        trial.sql("old_game", f"""INSERT INTO match_score (player_id, mode, match_id, difficulty, score,
            finished_at, leaderboard_eligible, coop_slot, outcome, reason, final_tick, boss_damage, boss_killer)
            VALUES ('{player}','COOP','{match}','HARD',{seat*110},{finished},1,{seat},'VICTORY','BOSS_DEFEATED',
                    720,{seat*60},{seat-1})""")
    trial.sql("old_game", f"""INSERT INTO match_score(player_id,mode,match_id,difficulty,score,finished_at,leaderboard_eligible)
              VALUES ('{ids[0]}','SOLO','hidden','MEDIUM',999,{finished},0)""")
    guest_fields = "SELECT player_id,nickname,created_at FROM {} ORDER BY player_id"
    history = "SELECT version,checksum FROM flyway_schema_history WHERE version IN ('1','2','3') ORDER BY version"
    before = trial.sql("old_game", SCORE_ROWS)
    players = trial.sql("old_game", guest_fields.format("player_account"))
    old_checksums = trial.sql("old_game", history)
    backup = trial.database("mysqldump", "-uroot", "--single-transaction", "--set-gtid-purged=OFF",
                            "--no-tablespaces", "--hex-blob", "old_game")
    trial.database("mysql", "-uroot", "new_game", data=backup)
    before_v5 = before
    if v4 is not None:
        v4_upload = dict(solo, clientMatchId="before-v5", difficulty="EASY")
        with trial.server(v4, "new_game", "v4-before") as port:
            assert trial.sql("new_game", MIGRATIONS).splitlines() == [b"1", b"2", b"3", b"4"]
            assert trial.sql("new_game", SCORE_ROWS) == before
            v4_guest = request(port, "/api/v2/guests", {"nickname": "升级前飞行员"}, expected=201)
            v4_receipt = request(port, "/api/v2/scores/solo", v4_upload, v4_guest["guestToken"], 201)
        before_v5 = trial.sql("new_game", SCORE_ROWS)
        v4_history = "SELECT version,checksum FROM flyway_schema_history WHERE version IN ('1','2','3','4') ORDER BY version"
        v4_guests = "SELECT player_id,nickname,created_at,credential_hash FROM guest_player ORDER BY player_id"
        before_v5_checksums = trial.sql("new_game", v4_history)
        before_v5_guests = trial.sql("new_game", v4_guests)

    migrated_count = len(before_v5.splitlines())
    with trial.server(new, "new_game", "new-upgrade") as port:
        assert trial.sql("new_game", SCORE_ROWS) == before_v5
        legacy_guests = """SELECT player_id,nickname,created_at FROM guest_player
                           WHERE credential_hash IS NULL ORDER BY player_id"""
        assert trial.sql("new_game", legacy_guests) == players
        assert trial.sql("new_game", history) == old_checksums
        assert trial.sql("new_game", "SELECT COUNT(*) FROM guest_player WHERE credential_hash IS NULL").strip() == b"2"
        v5_applied = b"5" in trial.sql("new_game", MIGRATIONS).splitlines()
        if v5_applied:
            assert trial.sql("new_game", "SELECT deleted FROM match_score ORDER BY id").splitlines() == [b"0"] * migrated_count
        if v4 is not None:
            assert v5_applied
            assert trial.sql("new_game", v4_history) == before_v5_checksums
            assert trial.sql("new_game", v4_guests) == before_v5_guests
            v4_token = v4_guest["guestToken"]
            assert request(port, "/api/v2/me", token=v4_token)["playerId"] == v4_guest["playerId"]
            v4_score_id = v4_receipt["recordId"]
            assert [row["id"] for row in request(port, "/api/v2/me/matches", token=v4_token)] == [v4_score_id]
            assert request(port, "/api/v2/scores/solo", v4_upload, v4_token) == {
                "recordId": v4_score_id, "created": False
            }
        assert trial.sql("new_game", "SHOW TABLES").splitlines() == [b"flyway_schema_history", b"guest_player", b"match_score"]
        board = request(port, "/api/v2/leaderboards?mode=SOLO&difficulty=MEDIUM")
        assert [row["matchId"] for row in board] == ["before-switch"]
        coop = request(port, "/api/v2/leaderboards?mode=COOP&difficulty=HARD")
        assert [row["score"] for row in coop] == [220, 110]
        assert all("bossDamage" not in row and "bossKiller" not in row for row in coop)
        request(port, "/api/v2/me", token=access, expected=401)
        guest = request(port, "/api/v2/guests", {"nickname": "旧飞行员"}, expected=201)
        token = guest["guestToken"]
        assert guest["playerId"] not in ids
        assert request(port, "/api/v2/me/matches", token=token) == []
        new_solo = dict(solo, clientMatchId="after-switch")
        receipt = request(port, "/api/v2/scores/solo", new_solo, token, 201)
    with trial.server(new, "new_game", "new-restart") as port:
        assert request(port, "/api/v2/me", token=token)["playerId"] == guest["playerId"]
        rows = request(port, "/api/v2/me/matches", token=token)
        assert len(rows) == 1 and rows[0]["id"] == receipt["recordId"]
        assert request(port, "/api/v2/scores/solo", new_solo, token)["recordId"] == receipt["recordId"]
    with trial.server(old, "old_game", "old-rollback") as port:
        access = request(port, "/api/v1/auth/login", {"username": "legacy_a", "password": password})["accessToken"]
        assert request(port, "/api/v1/me", token=access)["playerId"] == ids[0]
        assert len(request(port, "/api/v1/me/matches", token=access)) == 3
        assert trial.sql("old_game", SCORE_ROWS) == before
        assert trial.sql("new_game", "SELECT COUNT(*) FROM match_score").strip() == str(migrated_count + 1).encode()
    result = {"baselineAccounts": 2, "baselineScores": len(before.splitlines()), "migratedRowsIdentical": True,
              "scoreRowsSha256": hashlib.sha256(before).hexdigest(), "v1ToV3ChecksumsIdentical": True,
              "publicSoloRows": 1, "publicCoopRows": 2, "oldCredentialsRejected": True,
              "restartedGuestAndScoreVerified": True, "rollbackOldApiAndFourRowsVerified": True,
              "newDatabaseRowsKeptDuringRollback": migrated_count + 1,
              "v5DefaultFalseRows": migrated_count if v5_applied else 0}
    if v4 is not None:
        result.update(v4ScoreRowsPreserved=migrated_count, v4GuestRowsPreserved=len(before_v5_guests.splitlines()),
                      v1ToV4ChecksumsIdentical=True, v4GuestCredentialAndSoloReplayVerified=True)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("old_jar", type=Path)
    parser.add_argument("new_jar", type=Path)
    parser.add_argument("--v4-jar", type=Path, help="先用 V4 服务写入数据，再验证已存在的 V4 库升级至 V5")
    args = parser.parse_args()
    old, new = args.old_jar.resolve(strict=True), args.new_jar.resolve(strict=True)
    v4 = args.v4_jar.resolve(strict=True) if args.v4_jar else None
    password = secrets.token_urlsafe(32)
    env = {**os.environ, "MYSQL_ROOT_PASSWORD": password}
    container = subprocess.check_output(["docker", "run", "-d", "--rm", "-p", "127.0.0.1::3306",
                                         "-e", "MYSQL_ROOT_PASSWORD", "-e", "MYSQL_ROOT_HOST=%", "mysql:8.4.7"],
                                        text=True, env=env).strip()
    try:
        port = subprocess.check_output(["docker", "port", container, "3306/tcp"], text=True).strip().split(":")[-1]
        with tempfile.TemporaryDirectory(prefix="aircraft-guest-drill-") as directory:
            result = rehearse(Trial(container, int(port), password, Path(directory)), old, new, v4)
        print(json.dumps(result, indent=2))
    finally:
        subprocess.run(["docker", "stop", container], check=True, stdout=subprocess.DEVNULL)


if __name__ == "__main__":
    main()
