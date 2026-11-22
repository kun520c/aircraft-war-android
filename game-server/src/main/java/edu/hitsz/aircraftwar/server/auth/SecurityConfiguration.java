package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.account.Username;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;

@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class SecurityConfiguration {

    @Bean
    PasswordEncoder passwordEncoder(AuthProperties properties) {
        PasswordEncoder argon2 = new Argon2PasswordEncoder(16, 32, 1, 19456, 2);
        PasswordEncoder versioned = new DelegatingPasswordEncoder("argon2id-v1", Map.of("argon2id-v1", argon2));
        return new BoundedPasswordEncoder(versioned, properties);
    }

    @Bean
    UserDetailsService accountUsers(AuthMapper mapper) {
        return username -> {
            CredentialUser user = mapper.credentialsByUsername(Username.normalize(username));
            if (user == null) {
                throw new UsernameNotFoundException("账号或密码无效");
            }
            return user;
        };
    }

    @Bean
    PasswordLoginProvider passwordLoginProvider(UserDetailsService users, PasswordEncoder encoder,
            SessionRegistry sessions) {
        return new PasswordLoginProvider(users, encoder, sessions);
    }

    @Bean
    AuthenticationManager authenticationManager(PasswordLoginProvider provider) {
        return new ProviderManager(List.of(provider));
    }

    @Bean
    @ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
    SecurityFilterChain apiSecurity(HttpSecurity http, SessionRegistry sessions, AuthErrors errors) throws Exception {
        http.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        http.securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()));
        http.requestCache(cache -> cache.disable());
        http.formLogin(form -> form.disable());
        http.httpBasic(basic -> basic.disable());
        http.logout(logout -> logout.disable());

        // 只有显式 Bearer/JSON 凭据的原生客户端 API 免 CSRF；没有 Cookie 或 Basic 认证。
        http.csrf(csrf -> csrf.ignoringRequestMatchers("/api/v1/**"));
        http.exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(errors).accessDeniedHandler(errors));
        http.authorizeHttpRequests(authorize -> authorize
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/register", "/api/v1/auth/login").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/logout", "/api/v1/scores/solo").authenticated()
                .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                .requestMatchers("/api/v1/sessions").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/me", "/api/v1/me/matches", "/api/v1/leaderboards").authenticated()
                .requestMatchers(HttpMethod.GET, "/ws/v2/battle").authenticated()
                .anyRequest().denyAll());
        http.addFilterBefore(new OpaqueTokenAuthenticationFilter(sessions, errors), AnonymousAuthenticationFilter.class);
        return http.build();
    }
}
