package edu.hitsz.aircraftwar.server.auth;

import edu.hitsz.aircraftwar.server.auth.AuthModels.AuthenticatedPlayer;
import edu.hitsz.aircraftwar.server.auth.AuthModels.PlayerView;
import edu.hitsz.aircraftwar.server.auth.AuthModels.Tokens;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
public class AuthController {

    private final AuthService service;
    private final AuthRequestReader reader;
    private final AuthRateLimiter limits;

    public AuthController(AuthService service, AuthRequestReader reader, AuthRateLimiter limits) {
        this.service = service;
        this.reader = reader;
        this.limits = limits;
    }

    @PostMapping("/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public PlayerView register(HttpServletRequest request) {
        limits.request("register", request.getRemoteAddr());
        Map<String, String> input = reader.read(request, 4096, Set.of("username", "password", "nickname"));
        return service.register(input.get("username"), input.get("password"), input.get("nickname"));
    }

    @PostMapping("/auth/login")
    public Tokens login(HttpServletRequest request) {
        limits.request("login", request.getRemoteAddr());
        Map<String, String> input = reader.read(request, 2048, Set.of("username", "password"));
        return service.login(input.get("username"), input.get("password"));
    }

    @PostMapping("/auth/refresh")
    public Tokens refresh(HttpServletRequest request) {
        limits.request("refresh", request.getRemoteAddr());
        Map<String, String> input = reader.read(request, 512, Set.of("refreshToken"));
        return service.refresh(input.get("refreshToken"));
    }

    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(HttpServletRequest request) {
        limits.request("logout", request.getRemoteAddr());
        Map<String, String> input = reader.read(request, 512, Set.of("refreshToken"));
        service.logout(input.get("refreshToken"));
    }

    @GetMapping("/me")
    public PlayerView me(@AuthenticationPrincipal AuthenticatedPlayer player) {
        return player.profile();
    }

    @RequestMapping("/sessions")
    public void retiredGuestEndpoint() {
        throw new AuthFailure(AuthFailure.Code.NOT_FOUND);
    }
}
