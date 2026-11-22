package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

public final class OpaqueTokenAuthenticationFilter extends OncePerRequestFilter {

    private static final Set<String> PUBLIC_POSTS = Set.of("/api/v1/auth/register", "/api/v1/auth/login");
    private final SessionRegistry sessions;
    private final AuthErrors errors;

    public OpaqueTokenAuthenticationFilter(SessionRegistry sessions, AuthErrors errors) {
        this.sessions = sessions;
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (request.getServletPath().startsWith("/api/")) {
            response.setHeader("Cache-Control", "no-store");
        }

        boolean publicEndpoint = (request.getMethod().equals("POST") && PUBLIC_POSTS.contains(request.getServletPath()))
                || (request.getMethod().equals("GET") && request.getServletPath().equals("/actuator/health"))
                || request.getServletPath().equals("/api/v1/sessions");
        if (publicEndpoint) {
            chain.doFilter(request, response);
            return;
        }

        try {
            List<String> headers = Collections.list(request.getHeaders("Authorization"));
            if (!headers.isEmpty()) {
                if (headers.size() != 1 || !headers.getFirst().regionMatches(true, 0, "Bearer ", 0, 7)) {
                    throw new AuthFailure(AuthFailure.Code.UNAUTHENTICATED);
                }

                AuthenticatedPlayer player = sessions.authenticate(headers.getFirst().substring(7));
                SecurityContext context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(player, null, List.of()));
                SecurityContextHolder.setContext(context);
            }
        } catch (AuthFailure failure) {
            SecurityContextHolder.clearContext();
            errors.write(response, failure);
            return;
        }

        try {
            chain.doFilter(request, response);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
