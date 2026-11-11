package edu.hitsz.aircraftwar.server.session;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

@Component
final class SessionRequestReader {
    static final int MAX_BODY_BYTES = 1024;

    // 仅此接口使用严格解析器，不改变健康检查或其他 Spring 消息转换器。
    private final ObjectMapper json = JsonMapper.builder(JsonFactory.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    String readNickname(HttpServletRequest request) {
        byte[] body;
        try {
            body = readBody(request.getInputStream());
        } catch (IOException e) {
            throw new SessionException(SessionException.Error.INVALID_REQUEST);
        }
        requireJson(request.getContentType());
        try {
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(body)).toString();
            JsonNode root = json.readTree(text);
            if (root == null || !root.isObject() || root.size() != 1
                    || !root.has("nickname") || !root.get("nickname").isTextual()) {
                throw new SessionException(SessionException.Error.INVALID_REQUEST);
            }
            return root.get("nickname").textValue();
        } catch (CharacterCodingException | JsonProcessingException e) {
            throw new SessionException(SessionException.Error.INVALID_REQUEST);
        }
    }

    static byte[] readBody(InputStream input) throws IOException {
        // 不信任 Content-Length；分块传输也最多读取上限加一个字节再决定是否拒绝。
        byte[] body = input.readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw new SessionException(SessionException.Error.REQUEST_TOO_LARGE);
        }
        return body;
    }

    private static void requireJson(String contentType) {
        try {
            if (contentType != null) {
                MediaType type = MediaType.parseMediaType(contentType);
                if ("application".equalsIgnoreCase(type.getType())
                        && "json".equalsIgnoreCase(type.getSubtype())
                        && (type.getCharset() == null || StandardCharsets.UTF_8.equals(type.getCharset()))) {
                    return;
                }
            }
        } catch (IllegalArgumentException e) {
            // 非法媒体类型或未知字符集同样使用稳定错误，不回显头部值。
        }
        throw new SessionException(SessionException.Error.UNSUPPORTED_MEDIA_TYPE);
    }
}
