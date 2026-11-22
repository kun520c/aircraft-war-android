package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.auth.AuthModels.LoginResponse;
import java.util.List;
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
    private final SessionRegistry sessions;
    private final String dummyHash;

    public PasswordLoginProvider(UserDetailsService users, PasswordEncoder encoder, SessionRegistry sessions) {
        this.users = users;
        this.encoder = encoder;
        this.sessions = sessions;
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

            return new LoginAuthentication(sessions.login(user));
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

        private final LoginResponse response;

        private LoginAuthentication(LoginResponse response) {
            // 密码登录只返回响应，不保存 Servlet 会话；后续 Bearer 请求重新建立安全上下文。
            super(response.playerId(), null, List.of());
            this.response = response;
        }

        public LoginResponse response() {
            return response;
        }
    }
}
