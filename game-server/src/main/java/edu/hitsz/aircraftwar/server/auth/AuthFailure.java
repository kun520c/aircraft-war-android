package edu.hitsz.aircraftwar.server.auth;

public class AuthFailure extends RuntimeException {

    public enum Code {
        INVALID_REQUEST(400, "请求格式无效"),
        INVALID_USERNAME(400, "登录名格式无效"),
        INVALID_PASSWORD(400, "密码格式无效"),
        INVALID_NICKNAME(400, "昵称格式无效"),
        INVALID_CREDENTIALS(401, "账号或密码无效"),
        UNAUTHENTICATED(401, "请提供有效的登录凭据"),
        FORBIDDEN(403, "无权访问此资源"),
        NOT_FOUND(404, "接口不存在"),
        USERNAME_TAKEN(409, "该登录名不可用"),
        SCORE_CONFLICT(409, "该对局已保存不同的成绩"),
        SCORE_SERVICE_UNAVAILABLE(503, "成绩服务暂不可用"),
        REQUEST_TOO_LARGE(413, "请求体超过限制"),
        UNSUPPORTED_MEDIA_TYPE(415, "仅支持 UTF-8 JSON 请求"),
        RATE_LIMITED(429, "请求过于频繁，请稍后重试"),
        AUTH_SERVICE_UNAVAILABLE(503, "认证服务暂不可用"),
        AUTH_BUSY(503, "密码验证繁忙，请稍后重试"),
        INTERNAL_ERROR(500, "请求处理失败");

        private final int status;
        private final String message;

        Code(int status, String message) {
            this.status = status;
            this.message = message;
        }

        public int status() { return status; }
        public String message() { return message; }
    }

    private final Code code;
    private final long retryAfter;

    public AuthFailure(Code code) {
        this(code, 0);
    }

    public AuthFailure(Code code, long retryAfter) {
        super(code.message());
        this.code = code;
        this.retryAfter = retryAfter;
    }

    public Code code() { return code; }
    public long retryAfter() { return retryAfter; }
}
