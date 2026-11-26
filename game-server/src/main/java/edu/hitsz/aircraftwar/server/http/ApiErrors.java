package edu.hitsz.aircraftwar.server.http;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(ApiException.class)
    ResponseEntity<?> rejected(ApiException failure) {
        return ResponseEntity.status(failure.code.status)
                .body(Map.of("code", failure.code.name(), "message", failure.getMessage()));
    }

    @ExceptionHandler({DataAccessException.class, TransactionException.class})
    ResponseEntity<?> unavailable() {
        return rejected(new ApiException(ApiException.Code.SERVICE_UNAVAILABLE));
    }
}
