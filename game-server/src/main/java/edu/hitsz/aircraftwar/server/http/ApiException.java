package edu.hitsz.aircraftwar.server.http;

import org.springframework.http.HttpStatus;

public class ApiException extends RuntimeException {
    public enum Code {
        INVALID_REQUEST(HttpStatus.BAD_REQUEST, "请求字段或数值无效"),
        LENGTH_REQUIRED(HttpStatus.LENGTH_REQUIRED, "需要指定请求体长度"),
        REQUEST_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "请求体过大"),
        UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "需要 JSON 请求体"),
        UNAUTHENTICATED(HttpStatus.UNAUTHORIZED, "需要有效游客凭据"),
        SCORE_CONFLICT(HttpStatus.CONFLICT, "同一对局已经保存了不同成绩"),
        SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "数据库暂不可用");

        public final HttpStatus status;
        final String message;

        Code(HttpStatus status, String message) {
            this.status = status;
            this.message = message;
        }
    }

    public final Code code;

    public ApiException(Code code) {
        super(code.message);
        this.code = code;
    }
}
