package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.account.AccountRepository;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class AuthHttpIntegrationTest extends AuthHttpTestSupport {

    @Autowired
    private AccountRepository accounts;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private TokenCodec codec;

    @Autowired
    private org.springframework.security.authentication.AuthenticationManager authenticationManager;

    @Test
    void realHttpRegistrationLoginMeRefreshLogoutRoundTripKeepsIdentity() throws Exception {
        JsonNode registered = register("Pilot_01");
        assertThat(registered.size()).isEqualTo(4);
        assertThat(value(registered, "username")).isEqualTo("pilot_01");
        assertThat(count("auth_session")).isZero();
        assertThat(count("auth_refresh_token")).isZero();

        JsonNode signedIn = login("PILOT_01");
        assertThat(signedIn.size()).isEqualTo(8);
        assertThat(value(signedIn, "playerId")).isEqualTo(value(registered, "playerId"));
        assertThat(value(signedIn, "tokenType")).isEqualTo("Bearer");
        assertThat(codec.valid(value(signedIn, "accessToken"), "aw_at_")).isTrue();
        assertThat(codec.valid(value(signedIn, "refreshToken"), "aw_rt_")).isTrue();
        assertThat(Instant.parse(value(signedIn, "expiresAt"))).isEqualTo(clock.instant().plusSeconds(900));
        assertThat(Instant.parse(value(signedIn, "refreshExpiresAt"))).isEqualTo(clock.instant().plus(Duration.ofDays(7)));

        HttpResponse<String> me = me(value(signedIn, "accessToken"));
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(json.readTree(me.body())).isEqualTo(registered);
        assertThat(me.headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(me.headers().firstValue("Cache-Control")).contains("no-store");

        HttpResponse<String> renewed = refresh(value(signedIn, "refreshToken"));
        assertThat(renewed.statusCode()).isEqualTo(200);
        JsonNode tokens = json.readTree(renewed.body());
        assertThat(value(tokens, "playerId")).isEqualTo(value(registered, "playerId"));
        assertThat(value(tokens, "refreshExpiresAt")).isEqualTo(value(signedIn, "refreshExpiresAt"));
        assertThat(value(tokens, "accessToken").equals(value(signedIn, "accessToken"))).isFalse();
        assertThat(value(tokens, "refreshToken").equals(value(signedIn, "refreshToken"))).isFalse();
        error(me(value(signedIn, "accessToken")), 401, "UNAUTHENTICATED");
        assertThat(me(value(tokens, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_refresh_token WHERE used_at IS NULL", Long.class)).isOne();

        HttpResponse<String> ended = logout(value(tokens, "refreshToken"));
        assertThat(ended.statusCode()).isEqualTo(204);
        assertThat(ended.body()).isEmpty();
        error(me(value(tokens, "accessToken")), 401, "UNAUTHENTICATED");
        error(refresh(value(tokens, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
        assertThat(count("player_account")).isOne();
        assertThat(value(login("pilot_01"), "playerId")).isEqualTo(value(registered, "playerId"));
    }

    @Test
    void normalizedUsernameConflictNeverChangesAccountAndNicknameCanRepeat() throws Exception {
        JsonNode first = register("Pilot_one");
        String originalHash = jdbc.queryForObject("SELECT password_hash FROM player_account", String.class);

        error(post("/api/v1/auth/register", Map.of("username", "PILOT_ONE", "password", "Another_password_2026",
                "nickname", "替换昵称")), 409, "USERNAME_TAKEN");
        JsonNode second = register("pilot_two");

        assertThat(value(second, "playerId")).isNotEqualTo(value(first, "playerId"));
        assertThat(value(second, "nickname")).isEqualTo(value(first, "nickname"));
        assertThat(jdbc.queryForObject("SELECT password_hash FROM player_account WHERE username='pilot_one'", String.class)
                .equals(originalHash)).isTrue();
        assertThat(count("player_account")).isEqualTo(2);
    }

    @Test
    void passwordsUseSaltedArgon2idAndDisabledOrUnknownFailuresAreIndistinguishable() throws Exception {
        register("pilot_one");
        register("pilot_two");
        List<String> hashes = jdbc.queryForList("SELECT password_hash FROM player_account", String.class);

        assertThat(hashes.getFirst().startsWith("{argon2id-v1}$argon2id$v=19$m=19456,t=2,p=1$")).isTrue();
        assertThat(hashes.getFirst().equals(hashes.getLast())).isFalse();
        assertThat(encoder.matches(PASSWORD, hashes.getFirst())).isTrue();
        assertThat(hashes.getFirst().contains(PASSWORD)).isFalse();

        HttpResponse<String> wrong = post("/api/v1/auth/login", Map.of("username", "pilot_one", "password", "Wrong_password_2026"));
        HttpResponse<String> unknown = post("/api/v1/auth/login", Map.of("username", "missing_pilot", "password", PASSWORD));
        jdbc.update("UPDATE player_account SET status='DISABLED' WHERE username='pilot_one'");
        HttpResponse<String> disabled = post("/api/v1/auth/login", Map.of("username", "pilot_one", "password", PASSWORD));

        error(wrong, 401, "INVALID_CREDENTIALS");
        error(unknown, 401, "INVALID_CREDENTIALS");
        error(disabled, 401, "INVALID_CREDENTIALS");
        assertThat(wrong.body()).isEqualTo(unknown.body()).isEqualTo(disabled.body());
        assertThat(count("auth_session")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM player_account WHERE last_login_at IS NOT NULL", Long.class)).isZero();
    }

    @Test
    void a1UncredentialedAccountCannotBeActivatedByRegistrationOrLogin() throws Exception {
        var original = accounts.createWithoutCredentials("legacy_pilot", "旧账号");

        error(post("/api/v1/auth/register", Map.of("username", "legacy_pilot", "password", PASSWORD,
                "nickname", "新昵称")), 409, "USERNAME_TAKEN");
        error(post("/api/v1/auth/login", Map.of("username", "legacy_pilot", "password", PASSWORD)), 401, "INVALID_CREDENTIALS");

        assertThat(accounts.findByPlayerId(original.playerId())).contains(original);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM player_account", String.class)).isNull();
        assertThat(count("auth_session")).isZero();
    }

    @Test
    void laterLoginReplacesSessionAndDelayedOldLogoutCannotRevokeNewLogin() throws Exception {
        JsonNode registered = register("single_pilot");
        JsonNode old = login("single_pilot");
        clock.advance(Duration.ofSeconds(1));
        JsonNode current = login("single_pilot");

        assertThat(value(current, "playerId")).isEqualTo(value(registered, "playerId"));
        assertThat(count("auth_session")).isOne();
        assertThat(count("auth_refresh_token")).isOne();
        error(me(value(old, "accessToken")), 401, "UNAUTHENTICATED");
        error(refresh(value(old, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
        assertThat(logout(value(old, "refreshToken")).statusCode()).isEqualTo(204);
        assertThat(me(value(current, "accessToken")).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(2);
    }

    @Test
    void accessIsValidOnlyStrictlyBeforeExpiryAndRefreshDoesNotSlideSession() throws Exception {
        register("expiry_pilot");
        JsonNode login = login("expiry_pilot");
        Instant accessExpiry = Instant.parse(value(login, "expiresAt"));
        Instant sessionExpiry = Instant.parse(value(login, "refreshExpiresAt"));

        clock.set(accessExpiry.minusNanos(1));
        assertThat(me(value(login, "accessToken")).statusCode()).isEqualTo(200);
        clock.set(accessExpiry);
        error(me(value(login, "accessToken")), 401, "UNAUTHENTICATED");
        clock.set(sessionExpiry.minusSeconds(60));
        JsonNode renewed = json.readTree(refresh(value(login, "refreshToken")).body());
        assertThat(value(renewed, "expiresAt")).isEqualTo(value(login, "refreshExpiresAt"));
        assertThat(value(renewed, "refreshExpiresAt")).isEqualTo(value(login, "refreshExpiresAt"));

        clock.set(sessionExpiry.minusNanos(1));
        assertThat(me(value(renewed, "accessToken")).statusCode()).isEqualTo(200);
        clock.set(sessionExpiry);
        error(me(value(renewed, "accessToken")), 401, "UNAUTHENTICATED");
        error(refresh(value(renewed, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isOne();
        assertThat(logout(value(renewed, "refreshToken")).statusCode()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(2);
    }

    @Test
    void refreshReplayCommitsRevocationBeforeReturningUnauthorized() throws Exception {
        register("replay_pilot");
        JsonNode login = login("replay_pilot");
        HttpResponse<String> first = refresh(value(login, "refreshToken"));
        assertThat(first.statusCode()).isEqualTo(200);
        JsonNode issued = json.readTree(first.body());

        // 等价于第一次响应丢失后重发旧 refresh；服务端不能再次返回明文新凭据。
        error(refresh(value(login, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");

        error(me(value(issued, "accessToken")), 401, "UNAUTHENTICATED");
        error(refresh(value(issued, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
        assertThat(jdbc.queryForObject("SELECT revoked_at IS NOT NULL FROM auth_session", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(2);
        assertThat(logout(value(issued, "refreshToken")).statusCode()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(2);
    }

    @Test
    void concurrentRefreshHasOneWinnerThenRevokesThatWinnersTokens() throws Exception {
        register("race_refresh");
        JsonNode login = login("race_refresh");
        CyclicBarrier start = new CyclicBarrier(2);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();

        try (var workers = Executors.newFixedThreadPool(2)) {
            for (int index = 0; index < 2; index++) {
                futures.add(workers.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return refresh(value(login, "refreshToken"));
                }));
            }

            List<Integer> statuses = new ArrayList<>();
            JsonNode winner = null;
            for (Future<HttpResponse<String>> future : futures) {
                HttpResponse<String> result = future.get(20, TimeUnit.SECONDS);
                statuses.add(result.statusCode());
                if (result.statusCode() == 200) {
                    winner = json.readTree(result.body());
                } else {
                    error(result, 401, "INVALID_REFRESH_TOKEN");
                }
            }

            assertThat(statuses).containsExactlyInAnyOrder(200, 401);
            assertThat(winner != null).isTrue();
            error(me(value(winner, "accessToken")), 401, "UNAUTHENTICATED");
            error(refresh(value(winner, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
            assertThat(count("auth_refresh_token")).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM auth_refresh_token WHERE used_at IS NULL", Long.class)).isOne();
            assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(2);
        }
    }

    @Test
    void oldConsumedRefreshCanLogoutAndDuplicateLogoutDoesNotIncrementVersion() throws Exception {
        register("logout_pilot");
        JsonNode login = login("logout_pilot");
        JsonNode renewed = json.readTree(refresh(value(login, "refreshToken")).body());

        assertThat(logout(value(login, "refreshToken")).statusCode()).isEqualTo(204);
        assertThat(logout(value(login, "refreshToken")).statusCode()).isEqualTo(204);
        assertThat(logout(codec.generate("aw_rt_")).statusCode()).isEqualTo(204);
        assertThat(logout("invalid").statusCode()).isEqualTo(204);

        error(me(value(renewed, "accessToken")), 401, "UNAUTHENTICATED");
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isEqualTo(2);
        assertThat(count("player_account")).isOne();
    }

    @Test
    void queryCookieBasicRefreshAndDuplicateHeadersNeverAuthenticateMe() throws Exception {
        register("header_pilot");
        JsonNode login = login("header_pilot");
        String access = value(login, "accessToken");

        error(send("/api/v1/me", "GET", HttpRequest.BodyPublishers.noBody()), 401, "UNAUTHENTICATED");
        error(send("/api/v1/me?accessToken=" + access, "GET", HttpRequest.BodyPublishers.noBody()), 401, "UNAUTHENTICATED");
        error(send("/api/v1/me", "GET", HttpRequest.BodyPublishers.noBody(), "Cookie", "accessToken=" + access), 401, "UNAUTHENTICATED");
        error(send("/api/v1/me", "GET", HttpRequest.BodyPublishers.noBody(), "Authorization", "Basic " + access), 401, "UNAUTHENTICATED");
        error(me(value(login, "refreshToken")), 401, "UNAUTHENTICATED");
        error(me(codec.generate("aw_at_")), 401, "UNAUTHENTICATED");
        error(me(access + ", " + access), 401, "UNAUTHENTICATED");
        error(send("/api/v1/me", "GET", HttpRequest.BodyPublishers.noBody(), "Authorization", "Bearer " + access,
                "Authorization", "Bearer " + access), 401, "UNAUTHENTICATED");
        assertThat(me(access).statusCode()).isEqualTo(200);
        // 同一 HTTP 客户端复用连接，下一匿名请求也不能继承此前 SecurityContext。
        error(send("/api/v1/me", "GET", HttpRequest.BodyPublishers.noBody()), 401, "UNAUTHENTICATED");
    }

    @Test
    void principalOwnsPlayerIdAndDenyAllDistinguishesAnonymousFromAuthenticated() throws Exception {
        JsonNode alice = register("alice_pilot");
        JsonNode bob = register("bob_pilot");
        JsonNode login = login("alice_pilot");
        String access = value(login, "accessToken");

        HttpResponse<String> own = send("/api/v1/me?playerId=" + value(bob, "playerId"), "GET",
                HttpRequest.BodyPublishers.noBody(), "Authorization", "Bearer " + access);
        assertThat(own.statusCode()).isEqualTo(200);
        assertThat(value(json.readTree(own.body()), "playerId")).isEqualTo(value(alice, "playerId"));
        error(send("/api/v1/unknown", "GET", HttpRequest.BodyPublishers.noBody()), 401, "UNAUTHENTICATED");
        error(send("/api/v1/unknown", "GET", HttpRequest.BodyPublishers.noBody(), "Authorization", "Bearer " + access), 403, "FORBIDDEN");
        error(post("/api/v1/sessions", Map.of("nickname", "访客")), 404, "NOT_FOUND");
        error(post("/api/v1/me", Map.of("playerId", value(bob, "playerId"))), 401, "UNAUTHENTICATED");
    }

    @Test
    void publicRefreshIgnoresStaleAccessAndDatabaseStoresOnlyHashes() throws Exception {
        register("storage_pilot");
        JsonNode login = login("storage_pilot");
        byte[] accessHash = jdbc.queryForObject("SELECT access_token_hash FROM auth_session", byte[].class);
        byte[] refreshHash = jdbc.queryForObject("SELECT token_hash FROM auth_refresh_token", byte[].class);
        assertThat(java.util.Arrays.equals(accessHash, codec.hash(value(login, "accessToken")))).isTrue();
        assertThat(java.util.Arrays.equals(refreshHash, codec.hash(value(login, "refreshToken")))).isTrue();
        assertThat(accessHash.length).isEqualTo(32);
        assertThat(refreshHash.length).isEqualTo(32);
        var lastLogin = jdbc.queryForObject("SELECT last_login_at FROM player_account", java.time.LocalDateTime.class);

        clock.advance(Duration.ofMinutes(16));
        byte[] body = json.writeValueAsBytes(Map.of("refreshToken", value(login, "refreshToken")));
        HttpResponse<String> renewed = send("/api/v1/auth/refresh", "POST", HttpRequest.BodyPublishers.ofByteArray(body),
                "Content-Type", "application/json", "Authorization", "Bearer " + value(login, "accessToken"));

        assertThat(renewed.statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT last_login_at FROM player_account", java.time.LocalDateTime.class)).isEqualTo(lastLogin);
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isOne();
    }

    @Test
    void disablingAccountOrChangingAuthVersionInvalidatesPreviouslyIssuedTokens() throws Exception {
        register("state_pilot");
        JsonNode login = login("state_pilot");
        jdbc.update("UPDATE player_account SET auth_version=auth_version+1");

        error(me(value(login, "accessToken")), 401, "UNAUTHENTICATED");
        error(refresh(value(login, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
        JsonNode current = login("state_pilot");
        jdbc.update("UPDATE player_account SET status='DISABLED'");
        error(me(value(current, "accessToken")), 401, "UNAUTHENTICATED");
        error(refresh(value(current, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
    }

    @Test
    void authenticationManagerErasesPasswordAndDoesNotPutHashesOrTokensInPrincipal() throws Exception {
        register("erase_pilot");
        String hash = jdbc.queryForObject("SELECT password_hash FROM player_account", String.class);
        var request = org.springframework.security.authentication.UsernamePasswordAuthenticationToken
                .unauthenticated("erase_pilot", PASSWORD);

        var authenticated = (PasswordLoginProvider.LoginAuthentication) authenticationManager.authenticate(request);

        assertThat(request.getCredentials()).isNull();
        assertThat(authenticated.getCredentials()).isNull();
        assertThat(authenticated.getPrincipal()).isInstanceOf(java.util.UUID.class);
        for (String secret : List.of(PASSWORD, hash, authenticated.tokens().accessToken(), authenticated.tokens().refreshToken())) {
            assertThat(authenticated.toString().contains(secret)).isFalse();
            assertThat(authenticated.tokens().toString().contains(secret)).isFalse();
        }
    }

    @Test
    void refreshSucceedsOneNanosecondBeforeAbsoluteExpiryButFailsAtExpiry() throws Exception {
        register("last_instant");
        JsonNode original = login("last_instant");
        Instant expiry = Instant.parse(value(original, "refreshExpiresAt"));
        clock.set(expiry.minusNanos(1));

        HttpResponse<String> result = refresh(value(original, "refreshToken"));
        assertThat(result.statusCode()).isEqualTo(200);
        JsonNode renewed = json.readTree(result.body());
        assertThat(Instant.parse(value(renewed, "expiresAt"))).isEqualTo(expiry);
        assertThat(me(value(renewed, "accessToken")).statusCode()).isEqualTo(200);

        clock.set(expiry);
        error(refresh(value(renewed, "refreshToken")), 401, "INVALID_REFRESH_TOKEN");
        assertThat(jdbc.queryForObject("SELECT auth_version FROM player_account", Long.class)).isOne();
    }

    @Test
    void rejectionResponsesAndLogsNeverContainSecrets(CapturedOutput output) throws Exception {
        register("redact_pilot");
        JsonNode login = login("redact_pilot");
        String access = value(login, "accessToken");
        String refresh = value(login, "refreshToken");
        String hash = jdbc.queryForObject("SELECT password_hash FROM player_account", String.class);
        List<HttpResponse<String>> responses = List.of(
                me(access + "x"),
                refresh(refresh + "x"),
                post("/api/v1/auth/login", Map.of("username", "missing_pilot", "password", PASSWORD)),
                post("/api/v1/auth/register", Map.of("username", "redact_pilot", "password", PASSWORD, "nickname", "同名玩家")),
                send("/api/v1/auth/login", "POST", HttpRequest.BodyPublishers.ofString("{\"password\":\"" + PASSWORD),
                        "Content-Type", "application/json"));

        for (HttpResponse<String> response : responses) {
            assertThat(response.statusCode()).isBetween(400, 499);
            assertThat(response.body().contains(PASSWORD)).isFalse();
            assertThat(response.body().contains(access)).isFalse();
            assertThat(response.body().contains(refresh)).isFalse();
            assertThat(response.body().contains(hash)).isFalse();
        }
        String logs = output.getAll();
        for (String secret : List.of(PASSWORD, access, refresh, hash)) {
            assertThat(logs.contains(secret)).isFalse();
        }
    }
}
