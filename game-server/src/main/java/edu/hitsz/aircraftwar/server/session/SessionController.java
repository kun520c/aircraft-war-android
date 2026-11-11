package edu.hitsz.aircraftwar.server.session;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SessionController {
    private record ErrorResponse(String code, String message) {
    }

    private final SessionRequestReader requests;
    private final SessionService sessions;

    SessionController(SessionRequestReader requests, SessionService sessions) {
        this.requests = requests;
        this.sessions = sessions;
    }

    // 不用 consumes 或 @RequestBody 提前解析，确保字节上限优先于媒体类型与 JSON 校验。
    @PostMapping("/api/v1/sessions")
    ResponseEntity<IssuedSession> create(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .body(sessions.create(requests.readNickname(request)));
    }

    @ExceptionHandler(SessionException.class)
    ResponseEntity<ErrorResponse> reject(SessionException exception) {
        var error = exception.error();
        return ResponseEntity.status(error.status)
                .contentType(MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.noStore())
                .body(new ErrorResponse(error.name(), error.message));
    }
}
