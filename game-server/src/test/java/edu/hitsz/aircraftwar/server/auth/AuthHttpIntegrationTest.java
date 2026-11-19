package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import edu.hitsz.aircraftwar.server.account.AccountRepository;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
    void registrationLoginMeAndBearerLogoutRoundTripKeepsIdentity() throws Exception {
        JsonNode registered = register("Pilot_01");
        assertThat(registered.size()).isEqualTo(4);
        assertThat(value(registered, "username")).isEqualTo("pilot_01");
        assertThat(count("auth_session")).isZero();
        assertThat(count("auth_refresh_token")).isZero();

        JsonNode signedIn = login("PILOT_01");
        assertThat(signedIn.size()).isEqualTo(6);
        assertThat(value(signedIn, "playerId")).isEqualTo(value(registered, "playerId"));
        assertThat(value(signedIn, "tokenType")).isEqualTo("Bearer");
        assertThat(codec.valid(value(signedIn, "accessToken"))).isTrue();
        assertThat(signedIn.has("refreshToken")).isFalse();
        assertThat(Instant.parse(value(signedIn, "expiresAt"))).isEqualTo(clock.instant().plus(Duration.ofHours(2)));

        HttpResponse<String> me = me(value(signedIn, "accessToken"));
        assertThat(me.statusCode()).isEqualTo(200);
        assertThat(json.readTree(me.body())).isEqualTo(registered);
        assertThat(me.headers().firstValue("Set-Cookie")).isEmpty();
        assertThat(me.headers().firstValue("Cache-Control")).contains("no-store");

        String token = value(signedIn, "accessToken");
        error(post("/api/v1/auth/logout", Map.of("refreshToken", token)), 401, "UNAUTHENTICATED");
        assertThat(me(token).statusCode()).isEqualTo(200);
        error(send("/api/v1/auth/refresh", "POST", HttpRequest.BodyPublishers.noBody(),
                "Authorization", "Bearer " + token), 403, "FORBIDDEN");
        HttpResponse<String> ended = logout(token);
        assertThat(ended.statusCode()).isEqualTo(204);
        assertThat(ended.body()).isEmpty();
        error(me(token), 401, "UNAUTHENTICATED");
        error(logout(token), 401, "UNAUTHENTICATED");
        assertThat(count("auth_session")).isZero();
        assertThat(count("auth_refresh_token")).isZero();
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
        error(me(value(old, "accessToken")), 401, "UNAUTHENTICATED");
        error(logout(value(old, "accessToken")), 401, "UNAUTHENTICATED");
        assertThat(me(value(current, "accessToken")).statusCode()).isEqualTo(200);
    }

    @Test
    void accessIsValidOnlyStrictlyBeforeFixedExpiry() throws Exception {
        register("expiry_pilot");
        JsonNode login = login("expiry_pilot");
        Instant accessExpiry = Instant.parse(value(login, "expiresAt"));

        clock.set(accessExpiry.minusNanos(1));
        assertThat(me(value(login, "accessToken")).statusCode()).isEqualTo(200);
        clock.set(accessExpiry);
        error(me(value(login, "accessToken")), 401, "UNAUTHENTICATED");
        error(logout(value(login, "accessToken")), 401, "UNAUTHENTICATED");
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
        error(me("aw_rt_" + "A".repeat(43)), 401, "UNAUTHENTICATED");
        error(me(codec.generate()), 401, "UNAUTHENTICATED");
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
    void inProcessDisableInvalidatesExistingSessionAndPreventsLogin() throws Exception {
        var id = register("state_pilot");
        JsonNode login = login("state_pilot");
        sessions.disablePlayer(java.util.UUID.fromString(value(id, "playerId")));
        error(me(value(login, "accessToken")), 401, "UNAUTHENTICATED");
        error(post("/api/v1/auth/login", Map.of("username", "state_pilot", "password", PASSWORD)),
                401, "INVALID_CREDENTIALS");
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
        for (String secret : List.of(PASSWORD, hash, authenticated.response().accessToken())) {
            assertThat(authenticated.toString().contains(secret)).isFalse();
            assertThat(authenticated.response().toString().contains(secret)).isFalse();
        }
    }

    @Test
    void rejectionResponsesAndLogsNeverContainSecrets(CapturedOutput output) throws Exception {
        register("redact_pilot");
        JsonNode login = login("redact_pilot");
        String access = value(login, "accessToken");
        String hash = jdbc.queryForObject("SELECT password_hash FROM player_account", String.class);
        List<HttpResponse<String>> responses = List.of(
                me(access + "x"),
                logout(access + "x"),
                post("/api/v1/auth/login", Map.of("username", "missing_pilot", "password", PASSWORD)),
                post("/api/v1/auth/register", Map.of("username", "redact_pilot", "password", PASSWORD, "nickname", "同名玩家")),
                send("/api/v1/auth/login", "POST", HttpRequest.BodyPublishers.ofString("{\"password\":\"" + PASSWORD),
                        "Content-Type", "application/json"));

        for (HttpResponse<String> response : responses) {
            assertThat(response.statusCode()).isBetween(400, 499);
            assertThat(response.body().contains(PASSWORD)).isFalse();
            assertThat(response.body().contains(access)).isFalse();
            assertThat(response.body().contains(hash)).isFalse();
        }
        String logs = output.getAll();
        for (String secret : List.of(PASSWORD, access, hash)) {
            assertThat(logs.contains(secret)).isFalse();
        }
    }
}
