package edu.hitsz.aircraftwar.server.session;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.Instant;

public record IssuedSession(String playerId, String accessToken,
                            @JsonFormat(shape = JsonFormat.Shape.STRING) Instant expiresAt) {
    @Override
    public String toString() {
        // 防止常规对象日志意外输出完整凭据；HTTP 序列化仍使用 record 的字段访问器。
        return "IssuedSession[playerId=" + playerId + ", accessToken=<redacted>, expiresAt=" + expiresAt + "]";
    }
}
