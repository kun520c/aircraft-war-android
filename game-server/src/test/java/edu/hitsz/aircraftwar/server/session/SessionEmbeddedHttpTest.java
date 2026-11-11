package edu.hitsz.aircraftwar.server.session;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "aircraft.sessions.max-sessions=100"})
@Import(SessionEmbeddedHttpTest.FixedTime.class)
@ExtendWith(OutputCaptureExtension.class)
class SessionEmbeddedHttpTest {
    @TestConfiguration(proxyBeanMethods = false)
    static class FixedTime {
        @Bean
        @Primary
        Clock testClock() {
            return Clock.fixed(MutableClock.START, ZoneOffset.UTC);
        }
    }

    @LocalServerPort
    private int port;
    @Autowired
    private InMemorySessionStore store;
    @Autowired
    private SessionService service;
    private final ObjectMapper json = new ObjectMapper();

    @ParameterizedTest
    @CsvSource({"1023,false,201", "1024,false,201", "1025,false,413",
            "1023,true,201", "1024,true,201", "1025,true,413"})
    void enforcesBoundaryForFixedLengthAndChunkedWithoutContentLength(int length, boolean chunked, int expected) throws Exception {
        byte[] body = ("{\"nickname\":\"A\"}" + " ".repeat(length - 16)).getBytes(StandardCharsets.UTF_8);
        assertResponse(body, chunked, "application/json", expected, expected == 413 ? "REQUEST_TOO_LARGE" : null);
    }

    @Test
    void decodesUtf8SplitAcrossChunksAndRejectsMultibyteOverflow() throws Exception {
        byte[] accepted = ("{\"nickname\":\"飞\"}" + " ".repeat(1006)).getBytes(StandardCharsets.UTF_8);
        assertThat(accepted).hasSize(1024);
        assertResponse(accepted, true, "application/json;charset=UTF-8", 201, null);
        byte[] rejected = ("{\"nickname\":\"飞\"}" + " ".repeat(1007)).getBytes(StandardCharsets.UTF_8);
        assertResponse(rejected, true, "application/json", 413, "REQUEST_TOO_LARGE");
    }

    @Test
    void appliesNicknameWhitelistToActualChunkedRequests() throws Exception {
        String nickname = "𠮷".repeat(20);
        String body = "{\"nickname\":\"" + nickname + "\"}";
        assertThat(body.getBytes(StandardCharsets.UTF_8)).hasSize(95);
        var accepted = assertResponse(body.getBytes(StandardCharsets.UTF_8), true, "application/json", 201, null);
        assertThat(service.validate(accepted.body().get("accessToken").textValue()).orElseThrow().nickname())
                .isEqualTo(nickname);
        for (String invalid : new String[]{"𠮷".repeat(21), "🚀", "A B", "A!"}) {
            assertResponse(("{\"nickname\":\"" + invalid + "\"}").getBytes(StandardCharsets.UTF_8), true,
                    "application/json", 400, "INVALID_NICKNAME");
        }
    }

    @Test
    void sizeWinsOverWrongMediaTypeAndMalformedJsonOnActualServer() throws Exception {
        assertResponse("!".repeat(1025).getBytes(StandardCharsets.UTF_8), true, "text/plain", 413, "REQUEST_TOO_LARGE");
    }

    @Test
    void actualServerRejectsDuplicateFieldsWithoutRegistration() throws Exception {
        assertResponse("{\"nickname\":\"A\",\"nickname\":\"B\"}".getBytes(StandardCharsets.UTF_8), true,
                "application/json", 400, "INVALID_REQUEST");
    }

    @Test
    void postWithoutLengthOrTransferEncodingHasEmptyBodyAndReturns400() throws Exception {
        int before = store.storedCount();
        var response = exchange("POST /api/v1/sessions HTTP/1.1\r\nHost: localhost\r\nContent-Type: application/json\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        assertError(response, 400, "INVALID_REQUEST");
        assertThat(store.storedCount()).isEqualTo(before);
    }

    @Test
    void existingHealthEndpointWorksOverActualHttp() throws Exception {
        var response = exchange("GET /actuator/health HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body().get("status").textValue()).isEqualTo("UP");
    }

    @Test
    void successfulAndRejectedRequestsDoNotLogCredentials(CapturedOutput output) throws Exception {
        var issued = assertResponse("{\"nickname\":\"pilot\"}".getBytes(StandardCharsets.UTF_8), false,
                "application/json", 201, null);
        String token = issued.body().get("accessToken").textValue();
        assertResponse(("{\"nickname\":\"" + token + "\"}").getBytes(StandardCharsets.UTF_8), false,
                "application/json", 400, "INVALID_NICKNAME");
        assertThat(output.getAll().contains(token)).isFalse();
    }

    private Response assertResponse(byte[] body, boolean chunked, String type, int expected, String errorCode) throws Exception {
        int before = store.storedCount();
        var wire = new ByteArrayOutputStream();
        String framing = chunked ? "Transfer-Encoding: chunked\r\n" : "Content-Length: " + body.length + "\r\n";
        wire.write(("POST /api/v1/sessions HTTP/1.1\r\nHost: localhost\r\nContent-Type: " + type + "\r\n"
                + framing + "Connection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        if (chunked) {
            // 每块一个字节，明确不发送 Content-Length，也让多字节汉字跨块传输。
            for (byte value : body) {
                wire.write("1\r\n".getBytes(StandardCharsets.US_ASCII));
                wire.write(value);
                wire.write("\r\n".getBytes(StandardCharsets.US_ASCII));
            }
            wire.write("0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        } else {
            wire.write(body);
        }
        var response = exchange(wire.toByteArray());
        assertThat(response.status()).isEqualTo(expected);
        assertThat(response.headers().get("content-type")).startsWith("application/json");
        assertThat(response.headers().get("cache-control")).isEqualTo("no-store");
        if (expected == 201) {
            assertThat(response.body().size()).isEqualTo(3);
            assertThat(Instant.parse(response.body().get("expiresAt").textValue())).isEqualTo(MutableClock.START.plusSeconds(7200));
            var player = service.validate(response.body().get("accessToken").textValue()).orElseThrow();
            assertThat(player.playerId()).isEqualTo(response.body().get("playerId").textValue());
            assertThat(store.storedCount()).isEqualTo(before + 1);
        } else {
            assertError(response, expected, errorCode);
            assertThat(store.storedCount()).isEqualTo(before);
        }
        return response;
    }

    private void assertError(Response response, int status, String code) {
        assertThat(response.status()).isEqualTo(status);
        assertThat(response.body().size()).isEqualTo(2);
        assertThat(response.body().get("code").textValue()).isEqualTo(code);
        assertThat(response.body().get("message").isTextual()).isTrue();
    }

    private record Response(int status, Map<String, String> headers, JsonNode body) {
    }

    private Response exchange(byte[] request) throws IOException {
        try (var socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 5000);
            socket.setSoTimeout(5000);
            socket.getOutputStream().write(request);
            socket.getOutputStream().flush();
            InputStream input = socket.getInputStream();
            int status = Integer.parseInt(readLine(input).split(" ")[1]);
            var headers = new LinkedHashMap<String, String>();
            String line;
            while (!(line = readLine(input)).isEmpty()) {
                String[] parts = line.split(":", 2);
                headers.put(parts[0].toLowerCase(Locale.ROOT), parts[1].trim());
            }
            byte[] responseBody;
            if ("chunked".equalsIgnoreCase(headers.get("transfer-encoding"))) {
                var decoded = new ByteArrayOutputStream();
                int length;
                while ((length = Integer.parseInt(readLine(input).split(";", 2)[0], 16)) != 0) {
                    decoded.write(input.readNBytes(length));
                    assertThat(readLine(input)).isEmpty();
                }
                responseBody = decoded.toByteArray();
            } else if (headers.containsKey("content-length")) {
                responseBody = input.readNBytes(Integer.parseInt(headers.get("content-length")));
            } else {
                responseBody = input.readAllBytes();
            }
            return new Response(status, headers, json.readTree(responseBody));
        }
    }

    private static String readLine(InputStream input) throws IOException {
        var bytes = new ByteArrayOutputStream();
        int value;
        while ((value = input.read()) != -1) {
            if (value == '\n') {
                return bytes.toString(StandardCharsets.US_ASCII).replaceFirst("\\r$", "");
            }
            bytes.write(value);
        }
        throw new IOException("HTTP 响应意外结束");
    }
}
