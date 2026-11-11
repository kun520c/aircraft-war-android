package edu.hitsz.aircraftwar.server.session;

import org.springframework.http.HttpStatus;

final class SessionException extends RuntimeException {
    enum Error {
        INVALID_REQUEST(HttpStatus.BAD_REQUEST, "请求体必须是仅含字符串 nickname 的 JSON 对象"),
        INVALID_NICKNAME(HttpStatus.BAD_REQUEST, "昵称需为 1–20 个 Unicode 码点，仅限汉字、英文字母、数字和下划线"),
        REQUEST_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "请求体不能超过 1024 字节"),
        UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请使用 application/json 请求体"),
        SESSION_CAPACITY_EXCEEDED(HttpStatus.SERVICE_UNAVAILABLE, "会话容量已满，请稍后重试");

        final HttpStatus status;
        final String message;

        Error(HttpStatus status, String message) {
            this.status = status;
            this.message = message;
        }
    }

    private final Error error;

    SessionException(Error error) {
        // 异常只保留固定说明，不携带请求内容、凭据或解析器原始异常。
        super(error.message);
        this.error = error;
    }

    Error error() {
        return error;
    }
}
