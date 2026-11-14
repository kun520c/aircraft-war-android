package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.auth.AuthModels.Tokens;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 密码 Provider 同时负责验证后复核与会话提交，不把密码哈希放入认证 principal。 */
public final class PasswordLoginProvider implements AuthenticationProvider {

    private final UserDetailsService users;
    private final PasswordEncoder encoder;
    private final AuthTransactions transactions;
    private final String dummyHash;

    public PasswordLoginProvider(UserDetailsService users, PasswordEncoder encoder, AuthTransactions transactions) {
        this.users = users;
        this.encoder = encoder;
        this.transactions = transactions;
        this.dummyHash = encoder.encode("仅用于未知账号校验的随机占位_" + java.util.UUID.randomUUID());
    }

    @Override
    public Authentication authenticate(Authentication authentication) {
        CredentialUser user = null;
        try {
            try {
                user = (CredentialUser) users.loadUserByUsername(authentication.getName());
            } catch (UsernameNotFoundException unknown) {
                // 未知账号与无凭据账号也执行相同参数的 Argon2id 运算。
            }

            String hash = user == null || user.getPassword() == null ? dummyHash : user.getPassword();
            boolean matched = encoder.matches((String) authentication.getCredentials(), hash);
            if (!matched || user == null || !user.isEnabled()) {
                throw new BadCredentialsException("账号或密码无效");
            }

            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    Tokens tokens = transactions.login(user);
                    return new LoginAuthentication(tokens);
                } catch (DuplicateKeyException collision) {
                    // 失败事务已完整回滚；只对随机 ID/token 唯一冲突重新签发，最多三次。
                }
            }

            throw new AuthFailure(AuthFailure.Code.AUTH_SERVICE_UNAVAILABLE);
        } finally {
            if (user != null) {
                user.eraseCredentials();
            }
            if (authentication instanceof org.springframework.security.core.CredentialsContainer credentials) {
                credentials.eraseCredentials();
            }
        }
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return authentication == UsernamePasswordAuthenticationToken.class;
    }

    public static final class LoginAuthentication extends UsernamePasswordAuthenticationToken {

        private final Tokens tokens;

        private LoginAuthentication(Tokens tokens) {
            // 密码登录只返回响应，不保存 Servlet 会话；后续 Bearer 请求重新建立安全上下文。
            super(tokens.playerId(), null, List.of());
            this.tokens = tokens;
        }

        public Tokens tokens() {
            return tokens;
        }
    }
}
