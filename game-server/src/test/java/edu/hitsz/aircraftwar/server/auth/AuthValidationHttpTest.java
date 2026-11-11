package edu.hitsz.aircraftwar.server.auth;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.net.Socket;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class AuthValidationHttpTest extends AuthHttpTestSupport {

    static Stream<Arguments> invalidJson() {
        return Stream.of(
                Arguments.of("空请求", ""),
                Arguments.of("空对象", "{}"),
                Arguments.of("数组", "[]"),
                Arguments.of("根字符串", "\"hello\""),
                Arguments.of("根 null", "null"),
                Arguments.of("缺 password", "{\"username\":\"pilot_one\"}"),
                Arguments.of("null password", "{\"username\":\"pilot_one\",\"password\":null}"),
                Arguments.of("数字 password", "{\"username\":\"pilot_one\",\"password\":123456789012345}"),
                Arguments.of("数组 password", "{\"username\":\"pilot_one\",\"password\":[]}"),
                Arguments.of("布尔 username", "{\"username\":true,\"password\":\"TestOnly_password_2026\"}"),
                Arguments.of("未知字段", "{\"username\":\"pilot_one\",\"password\":\"TestOnly_password_2026\",\"playerId\":\"forged\"}"),
                Arguments.of("重复字段", "{\"username\":\"pilot_one\",\"password\":\"TestOnly_password_2026\",\"password\":\"different_password\"}"),
                Arguments.of("多个根对象", "{\"username\":\"pilot_one\",\"password\":\"TestOnly_password_2026\"}{}"),
                Arguments.of("尾随文本", "{\"username\":\"pilot_one\",\"password\":\"TestOnly_password_2026\"}x"),
                Arguments.of("截断", "{\"username\":\"pilot_one\",\"password\":\"unfinished"),
                Arguments.of("过深对象", "{\"username\":\"pilot_one\",\"password\":{\"x\":{\"x\":{\"x\":{\"x\":0}}}}}"));
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("invalidJson")
    void rejectsMalformedStructureWithoutCoercion(String label, String body) throws Exception {
        HttpResponse<String> response = send("/api/v1/auth/login", "POST", HttpRequest.BodyPublishers.ofString(body),
                "Content-Type", "application/json");

        error(response, 400, "INVALID_REQUEST");
        assertThat(count("player_account")).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/xml", "application/problem+json", "application/json;charset=ISO-8859-1",
            "application/json;charset=unknown-charset", "garbage"})
    void rejectsUnsupportedMediaType(String contentType) throws Exception {
        HttpResponse<String> response = send("/api/v1/auth/login", "POST", HttpRequest.BodyPublishers.ofString("{}"),
                "Content-Type", contentType);

        error(response, 415, "UNSUPPORTED_MEDIA_TYPE");
    }

    @Test
    void rejectsMissingMediaTypeEncodingAndMalformedUtf8() throws Exception {
        error(send("/api/v1/auth/login", "POST", HttpRequest.BodyPublishers.ofString("{}")), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(send("/api/v1/auth/login", "POST", HttpRequest.BodyPublishers.ofString("{}"), "Content-Type", "application/json",
                "Content-Encoding", "gzip"), 415, "UNSUPPORTED_MEDIA_TYPE");
        error(send("/api/v1/auth/login", "POST", HttpRequest.BodyPublishers.ofByteArray(new byte[]{(byte) 0xC3, 0x28}),
                "Content-Type", "application/json"), 400, "INVALID_REQUEST");
    }

    static Stream<Arguments> limits() {
        return Stream.of(Arguments.of("register", 4096), Arguments.of("login", 2048),
                Arguments.of("refresh", 512), Arguments.of("logout", 512));
    }

    @ParameterizedTest(name = "{0} 的实际字节上限 {1}")
    @MethodSource("limits")
    void enforcesByteLimitForFixedAndChunkedBodiesBeforeMediaOrJson(String operation, int limit) throws Exception {
        String path = "/api/v1/auth/" + operation;
        byte[] exact = " ".repeat(limit).getBytes(StandardCharsets.UTF_8);
        byte[] over = " ".repeat(limit + 1).getBytes(StandardCharsets.UTF_8);

        error(send(path, "POST", HttpRequest.BodyPublishers.ofByteArray(exact), "Content-Type", "application/json"), 400, "INVALID_REQUEST");
        error(send(path, "POST", HttpRequest.BodyPublishers.ofByteArray(over), "Content-Type", "text/plain"), 413, "REQUEST_TOO_LARGE");
        error(send(path, "POST", HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(over)),
                "Content-Type", "application/json"), 413, "REQUEST_TOO_LARGE");
    }

    @Test
    void acceptsValidChunkedJsonAndExactLimitWithoutRequiringContentLength() throws Exception {
        register("chunk_pilot");
        String body = json.writeValueAsString(Map.of("username", "chunk_pilot", "password", PASSWORD));
        byte[] exact = (body + " ".repeat(2048 - body.getBytes(StandardCharsets.UTF_8).length)).getBytes(StandardCharsets.UTF_8);

        HttpResponse<String> response = send("/api/v1/auth/login", "POST",
                HttpRequest.BodyPublishers.ofInputStream(() -> new ByteArrayInputStream(exact)),
                "Content-Type", "application/json; charset=UTF-8");

        assertThat(response.statusCode()).isEqualTo(200);
    }

    @Test
    void overLimitChunkedRequestReturnsBeforeClientFinishesBody() throws Exception {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            String headers = "POST /api/v1/auth/refresh HTTP/1.1\r\nHost: localhost\r\n"
                    + "Content-Type: application/json\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n";
            // 声明一个尚未写完的 chunk，只发送 limit + 1 字节；服务端不应继续等待其余数据。
            socket.getOutputStream().write((headers + "1000\r\n" + " ".repeat(513)).getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();

            var reader = new java.io.BufferedReader(new java.io.InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
            assertThat(reader.readLine()).startsWith("HTTP/1.1 413");
        }
    }

    static Stream<Arguments> invalidFields() {
        return Stream.of(
                Arguments.of("短 username", "username", "abc", "INVALID_USERNAME"),
                Arguments.of("首位数字", "username", "1pilot", "INVALID_USERNAME"),
                Arguments.of("空格 username", "username", " pilot_one", "INVALID_USERNAME"),
                Arguments.of("短密码", "password", "x".repeat(14), "INVALID_PASSWORD"),
                Arguments.of("长密码", "password", "x".repeat(65), "INVALID_PASSWORD"),
                Arguments.of("密码换行", "password", "x".repeat(15) + "\n", "INVALID_PASSWORD"),
                Arguments.of("密码 C1 控制字符", "password", "x".repeat(15) + "\u0085", "INVALID_PASSWORD"),
                Arguments.of("密码孤立代理项", "password", "x".repeat(15) + "\uD800", "INVALID_PASSWORD"),
                Arguments.of("空昵称", "nickname", "", "INVALID_NICKNAME"),
                Arguments.of("昵称空白", "nickname", "飞 行", "INVALID_NICKNAME"),
                Arguments.of("昵称 Emoji", "nickname", "✈️", "INVALID_NICKNAME"),
                Arguments.of("昵称孤立代理项", "nickname", "\uDC00", "INVALID_NICKNAME"));
    }

    @ParameterizedTest(name = "{index}: {0}")
    @MethodSource("invalidFields")
    void validatesContentOnlyAfterStructure(String label, String field, String value, String code) throws Exception {
        Map<String, String> fields = new java.util.HashMap<>(Map.of("username", "valid_pilot", "password", PASSWORD, "nickname", "飞行员"));
        fields.put(field, value);

        error(post("/api/v1/auth/register", fields), 400, code);
        assertThat(count("player_account")).isZero();
    }

    @ParameterizedTest(name = "Unicode 密码边界 {index}")
    @ValueSource(strings = {"               ", "密码可以包含汉字以及各种正常字符", "a23456789012345 ", "🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀🚀"})
    void passwordIsNotTrimmedOrNormalizedAndUsesCodePoints(String password) throws Exception {
        HttpResponse<String> created = post("/api/v1/auth/register", Map.of("username", "unicode_pilot", "password", password, "nickname", "玩家"));
        assertThat(created.statusCode()).isEqualTo(201);

        HttpResponse<String> signedIn = post("/api/v1/auth/login", Map.of("username", "unicode_pilot", "password", password));
        assertThat(signedIn.statusCode()).isEqualTo(200);
        error(post("/api/v1/auth/login", Map.of("username", "unicode_pilot", "password", password + "x")), 401, "INVALID_CREDENTIALS");
    }

    @Test
    void maximumSupplementaryPasswordIsAcceptedAndRefreshShapeHasSeparateErrors() throws Exception {
        String password = "🚀".repeat(64);
        assertThat(password.getBytes(StandardCharsets.UTF_8).length).isEqualTo(256);
        assertThat(post("/api/v1/auth/register", Map.of("username", "long_pilot", "password", password, "nickname", "玩家")).statusCode()).isEqualTo(201);
        assertThat(post("/api/v1/auth/login", Map.of("username", "long_pilot", "password", password)).statusCode()).isEqualTo(200);

        error(post("/api/v1/auth/refresh", Map.of("refreshToken", "invalid")), 401, "INVALID_REFRESH_TOKEN");
        error(post("/api/v1/auth/refresh", Map.of()), 400, "INVALID_REQUEST");
        error(post("/api/v1/auth/logout", Map.of()), 400, "INVALID_REQUEST");
        error(post("/api/v1/auth/login", Map.of("username", "long_pilot", "password", password, "playerId", "forged")), 400, "INVALID_REQUEST");
    }
}
