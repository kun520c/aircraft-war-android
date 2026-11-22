package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.account.Nickname;
import edu.hitsz.aircraftwar.server.account.Username;
import edu.hitsz.aircraftwar.server.auth.AuthModels.PlayerView;
import edu.hitsz.aircraftwar.server.auth.AuthModels.LoginResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final Clock clock;
    private final AuthMapper mapper;
    private final PasswordEncoder encoder;
    private final AuthenticationManager authenticationManager;
    private final AuthRateLimiter limits;

    public AuthService(Clock clock, AuthMapper mapper, PasswordEncoder encoder,
            AuthenticationManager authenticationManager, AuthRateLimiter limits) {
        this.clock = clock;
        this.mapper = mapper;
        this.encoder = encoder;
        this.authenticationManager = authenticationManager;
        this.limits = limits;
    }

    public PlayerView register(String rawUsername, String password, String rawNickname) {
        String username = username(rawUsername);
        validatePassword(password);
        String nickname;
        try {
            nickname = Nickname.normalize(rawNickname);
        } catch (IllegalArgumentException invalid) {
            throw new AuthFailure(AuthFailure.Code.INVALID_NICKNAME);
        }

        String hash = encoder.encode(password);
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                UUID id = UUID.randomUUID();
                Instant created = clock.instant().truncatedTo(ChronoUnit.MICROS);
                mapper.register(id.toString(), username, nickname, hash, LocalDateTime.ofInstant(created, ZoneOffset.UTC));
                return new PlayerView(id, username, nickname, created);
            } catch (DuplicateKeyException collision) {
                CredentialUser existing = mapper.credentialsByUsername(username);
                if (existing != null) {
                    existing.eraseCredentials();
                    throw new AuthFailure(AuthFailure.Code.USERNAME_TAKEN);
                }
            }
        }

        throw new AuthFailure(AuthFailure.Code.AUTH_SERVICE_UNAVAILABLE);
    }

    public LoginResponse login(String rawUsername, String password) {
        String username = username(rawUsername);
        validatePassword(password);
        limits.checkLogin(username);

        UsernamePasswordAuthenticationToken request = UsernamePasswordAuthenticationToken.unauthenticated(
                username, password);
        try {
            PasswordLoginProvider.LoginAuthentication authenticated =
                    (PasswordLoginProvider.LoginAuthentication) authenticationManager.authenticate(request);
            limits.loginSucceeded(username);
            return authenticated.response();
        } catch (BadCredentialsException invalid) {
            limits.loginFailed(username);
            throw new AuthFailure(AuthFailure.Code.INVALID_CREDENTIALS);
        } finally {
            request.eraseCredentials();
        }
    }

    private String username(String raw) {
        try {
            return Username.normalize(raw);
        } catch (IllegalArgumentException invalid) {
            throw new AuthFailure(AuthFailure.Code.INVALID_USERNAME);
        }
    }

    private void validatePassword(String password) {
        if (password == null) {
            throw new AuthFailure(AuthFailure.Code.INVALID_PASSWORD);
        }

        int count = password.codePointCount(0, password.length());
        boolean invalidCharacter = password.codePoints().anyMatch(codePoint ->
                Character.isISOControl(codePoint) || (codePoint >= 0xD800 && codePoint <= 0xDFFF));
        if (count < 15 || count > 64 || invalidCharacter
                || password.getBytes(StandardCharsets.UTF_8).length > 256) {
            throw new AuthFailure(AuthFailure.Code.INVALID_PASSWORD);
        }
    }
}
