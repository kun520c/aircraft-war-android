package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

@Component
public class AuthRequestReader {

    private final ObjectMapper json;

    public AuthRequestReader() {
        JsonFactory factory = JsonFactory.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(4).build())
                .build();
        this.json = new ObjectMapper(factory);
    }

    public Map<String, String> read(HttpServletRequest request, int limit, Set<String> fields) {
        JsonNode root = readObject(request, limit, fields);
        Map<String, String> values = new HashMap<>();
        for (String field : fields) {
            JsonNode value = root.get(field);
            if (!value.isTextual()) throw new AuthFailure(AuthFailure.Code.INVALID_REQUEST);
            values.put(field, value.textValue());
        }
        return values;
    }

    public JsonNode readObject(HttpServletRequest request, int limit, Set<String> fields) {
        byte[] bytes;
        try {
            // 不信任 Content-Length；chunked 也最多读取 limit + 1 个字节。
            // 避免 readNBytes(int) 读满后的零长度 read：Tomcat 可能在该调用中等待下一个 chunk。
            byte[] buffer = new byte[limit + 1];
            int count = 0;
            var input = request.getInputStream();
            while (count < buffer.length) {
                int read = input.read(buffer, count, buffer.length - count);
                if (read < 0) {
                    break;
                }
                count += read;
            }
            bytes = java.util.Arrays.copyOf(buffer, count);
        } catch (IOException unreadable) {
            throw new AuthFailure(AuthFailure.Code.INVALID_REQUEST);
        }
        if (bytes.length > limit) {
            throw new AuthFailure(AuthFailure.Code.REQUEST_TOO_LARGE);
        }

        checkMediaType(request);
        String content = decode(bytes);
        try (JsonParser parser = json.createParser(content)) {
            JsonNode root = json.readTree(parser);
            if (root == null || !root.isObject() || root.size() != fields.size() || parser.nextToken() != null) {
                throw new AuthFailure(AuthFailure.Code.INVALID_REQUEST);
            }

            for (String field : fields) {
                if (!root.hasNonNull(field)) throw new AuthFailure(AuthFailure.Code.INVALID_REQUEST);
            }
            return root;
        } catch (IOException malformed) {
            // Jackson 异常可能包含原文；不把异常消息、cause 或请求体交给日志与客户端。
            throw new AuthFailure(AuthFailure.Code.INVALID_REQUEST);
        }
    }

    private String decode(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException malformed) {
            throw new AuthFailure(AuthFailure.Code.INVALID_REQUEST);
        }
    }

    private void checkMediaType(HttpServletRequest request) {
        if (request.getHeader("Content-Encoding") != null
                || Collections.list(request.getHeaders("Content-Type")).size() != 1) {
            throw new AuthFailure(AuthFailure.Code.UNSUPPORTED_MEDIA_TYPE);
        }

        try {
            MediaType type = MediaType.parseMediaType(request.getContentType());
            if (!"application".equalsIgnoreCase(type.getType()) || !"json".equalsIgnoreCase(type.getSubtype())
                    || (type.getCharset() != null && !StandardCharsets.UTF_8.equals(type.getCharset()))) {
                throw new AuthFailure(AuthFailure.Code.UNSUPPORTED_MEDIA_TYPE);
            }
        } catch (IllegalArgumentException invalid) {
            throw new AuthFailure(AuthFailure.Code.UNSUPPORTED_MEDIA_TYPE);
        }
    }
}
