package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.dao.DataAccessException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class AuthErrors implements AuthenticationEntryPoint, AccessDeniedHandler {

    public record ErrorBody(String code, String message) {
    }

    private final ObjectMapper json;

    public AuthErrors(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException failure)
            throws IOException {
        write(response, new AuthFailure(AuthFailure.Code.UNAUTHENTICATED));
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, AccessDeniedException failure)
            throws IOException {
        write(response, new AuthFailure(AuthFailure.Code.FORBIDDEN));
    }

    @ExceptionHandler(AuthFailure.class)
    public void business(AuthFailure failure, HttpServletResponse response) throws IOException {
        write(response, failure);
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    public void unavailable(Exception failure, HttpServletResponse response) throws IOException {
        write(response, new AuthFailure(AuthFailure.Code.AUTH_SERVICE_UNAVAILABLE));
    }

    @ExceptionHandler(Exception.class)
    public void unexpected(Exception failure, HttpServletResponse response) throws IOException {
        write(response, new AuthFailure(AuthFailure.Code.INTERNAL_ERROR));
    }

    public void write(HttpServletResponse response, AuthFailure failure) throws IOException {
        response.setStatus(failure.code().status());
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        if (failure.code() == AuthFailure.Code.UNAUTHENTICATED) {
            response.setHeader("WWW-Authenticate", "Bearer");
        }
        if (failure.retryAfter() > 0) {
            response.setHeader("Retry-After", Long.toString(failure.retryAfter()));
        }

        byte[] body = json.writeValueAsBytes(new ErrorBody(failure.code().name(), failure.code().message()));
        response.getOutputStream().write(body);
        // 立即提交拒绝响应，不等待客户端补完已超限的 chunked 请求体。
        response.flushBuffer();
    }
}
