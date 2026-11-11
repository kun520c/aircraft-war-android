package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.account.Nickname;
import edu.hitsz.aircraftwar.server.account.Username;
import edu.hitsz.aircraftwar.server.auth.AuthModels.PlayerView;
import edu.hitsz.aircraftwar.server.auth.AuthModels.RefreshResult;
import edu.hitsz.aircraftwar.server.auth.AuthModels.Tokens;
import java.nio.charset.StandardCharsets;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final AuthTransactions transactions;
    private final AuthMapper mapper;
    private final PasswordEncoder encoder;
    private final AuthenticationManager authenticationManager;
    private final TokenCodec codec;
    private final AuthRateLimiter limits;

    public AuthService(AuthTransactions transactions, AuthMapper mapper, PasswordEncoder encoder,
            AuthenticationManager authenticationManager, TokenCodec codec, AuthRateLimiter limits) {
        this.transactions = transactions;
        this.mapper = mapper;
        this.encoder = encoder;
        this.authenticationManager = authenticationManager;
        this.codec = codec;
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
                return transactions.register(username, nickname, hash);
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

    public Tokens login(String rawUsername, String password) {
        String username = username(rawUsername);
        validatePassword(password);
        limits.checkLogin(username);

        UsernamePasswordAuthenticationToken request = UsernamePasswordAuthenticationToken.unauthenticated(
                username, password);
        try {
            PasswordLoginProvider.LoginAuthentication authenticated =
                    (PasswordLoginProvider.LoginAuthentication) authenticationManager.authenticate(request);
            limits.loginSucceeded(username);
            return authenticated.tokens();
        } catch (BadCredentialsException invalid) {
            limits.loginFailed(username);
            throw new AuthFailure(AuthFailure.Code.INVALID_CREDENTIALS);
        } catch (AuthFailure failure) {
            if (failure.code() == AuthFailure.Code.INVALID_CREDENTIALS) {
                limits.loginFailed(username);
            }
            throw failure;
        } finally {
            request.eraseCredentials();
        }
    }

    public Tokens refresh(String rawRefresh) {
        if (!codec.valid(rawRefresh, "aw_rt_")) {
            throw new AuthFailure(AuthFailure.Code.INVALID_REFRESH_TOKEN);
        }

        byte[] hash = codec.hash(rawRefresh);
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                RefreshResult result = transactions.refresh(hash);
                if (result.tokens() == null) {
                    // 事务代理已经完成提交，包括重放导致的撤销；此处抛异常不会撤销该提交。
                    throw new AuthFailure(AuthFailure.Code.INVALID_REFRESH_TOKEN);
                }
                return result.tokens();
            } catch (DuplicateKeyException collision) {
                // 轮换失败会回滚 used_at 和 access；原 refresh 仍然可以参与下一次尝试。
            }
        }

        throw new AuthFailure(AuthFailure.Code.AUTH_SERVICE_UNAVAILABLE);
    }

    public void logout(String rawRefresh) {
        if (codec.valid(rawRefresh, "aw_rt_")) {
            transactions.logout(codec.hash(rawRefresh));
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
