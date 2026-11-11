package edu.hitsz.aircraftwar.server.session;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SessionHttpTest {
    private final ObjectMapper json = new ObjectMapper();
    private MutableClock clock;
    private InMemorySessionStore store;
    private SessionService service;
    private MockMvc http;

    @BeforeEach
    void setUp() {
        clock = new MutableClock();
        store = new InMemorySessionStore(new SessionProperties(Duration.ofHours(2), 2), clock);
        service = new SessionService(store, new SecureRandom());
        http = MockMvcBuilders.standaloneSetup(new SessionController(new SessionRequestReader(), service)).build();
    }

    @Test
    void returnsExactSuccessFieldsAndIndependentIdentity() throws Exception {
        var first = success("{\"nickname\":\"  飞行员_A01  \"}");
        var second = success("{\"nickname\":\"飞行员_A01\"}");
        assertThat(first.size()).isEqualTo(3);
        assertThat(first.get("playerId").isTextual()).isTrue();
        assertThat(first.get("playerId").textValue()).isNotBlank().isNotEqualTo(second.get("playerId").textValue());
        assertThat(first.get("accessToken").textValue()).matches("[A-Za-z0-9_-]{43}")
                .isNotEqualTo(second.get("accessToken").textValue());
        assertThat(Instant.parse(first.get("expiresAt").textValue())).isEqualTo(MutableClock.START.plusSeconds(7200));
        assertThat(service.validate(first.get("accessToken").textValue()))
                .contains(new PlayerIdentity(first.get("playerId").textValue(), "飞行员_A01"));
        assertThat(service.validate(second.get("accessToken").textValue()))
                .contains(new PlayerIdentity(second.get("playerId").textValue(), "飞行员_A01"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-11-11T08:00:00Z", "2026-11-11T08:00:00.123456789Z"})
    void serializesUtcExpiryWithoutAssumingFractionLength(String now) throws Exception {
        clock.set(Instant.parse(now));
        var response = success("{\"nickname\":\"A\"}");
        assertThat(response.get("expiresAt").textValue())
                .matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,9})?Z");
        assertThat(Instant.parse(response.get("expiresAt").textValue())).isEqualTo(clock.instant().plusSeconds(7200));
    }

    @ParameterizedTest
    @MethodSource("invalidRequests")
    void rejectsStructureAndNicknameWithoutRegisteringSession(String body, String code) throws Exception {
        var existing = service.create("existing");
        reject(post("/api/v1/sessions").contentType("application/json").content(body.getBytes(StandardCharsets.UTF_8)), 400, code);
        assertThat(service.validate(existing.accessToken())).isPresent();
    }

    static Stream<Arguments> invalidRequests() {
        Stream<Arguments> structures = Stream.of("", " ", "{}", "null", "[]", "42", "\"A\"",
                "{\"nickname\":null}", "{\"nickname\":42}", "{\"nickname\":true}",
                "{\"nickname\":[]}", "{\"nickname\":{}}", "{\"nickname\":\"A\",\"extra\":1}",
                "{\"nickname\":\"A\",\"playerId\":\"forged\"}", "{\"nickname\":\"A\",\"accessToken\":\"forged\"}",
                "{\"nickname\":\"A\",\"nickname\":\"B\"}", "{\"nickname\":\"A\",\"nick\\u006eame\":\"B\"}",
                "{\"nickname\":", "{\"nickname\":\"A\"}{}", "{\"nickname\":\"A\",}", "{'nickname':'A'}")
                .map(body -> Arguments.of(body, "INVALID_REQUEST"));
        Stream<Arguments> nicknames = Stream.of("", "   ", "A".repeat(21), "𠮷".repeat(21),
                        "🚀", "🚀".repeat(20), "🚀".repeat(21), "A-B", "A!", "e\u0301", "Ａ", "１", "⼀", "々", "〇")
                .map(nickname -> Arguments.of("{\"nickname\":\"" + nickname + "\"}", "INVALID_NICKNAME"));
        Stream<Arguments> escapes = Stream.of("\\nsecret", "A\\t", "A\\u0085B", "\\ud800", "\\udc00", "A\\ud800B",
                        "\\ud83d\\ude80", "A\\u200bB", "\\ufeffA")
                .map(nickname -> Arguments.of("{\"nickname\":\"" + nickname + "\"}", "INVALID_NICKNAME"));
        return Stream.concat(structures, Stream.concat(nicknames, escapes));
    }

    @Test
    void acceptsTwentyHanAndEscapedSurrogatePair() throws Exception {
        String body = "{\"nickname\":\"" + "𠮷".repeat(20) + "\"}";
        assertThat(body.getBytes(StandardCharsets.UTF_8)).hasSize(95);
        success(body);
        var second = success("{\"nickname\":\"\\ud842\\udfb7\"}");
        assertThat(service.validate(second.get("accessToken").textValue()).orElseThrow().nickname()).isEqualTo("𠮷");
    }

    @ParameterizedTest
    @ValueSource(strings = {"A", "汉", "0", "_", "abcdefghijklmnopqrst", "飞行员_A01"})
    void acceptsAllowedNicknameCharacters(String nickname) throws Exception {
        var response = success("{\"nickname\":\"" + nickname + "\"}");
        assertThat(service.validate(response.get("accessToken").textValue()).orElseThrow().nickname()).isEqualTo(nickname);
    }

    @ParameterizedTest
    @MethodSource("edu.hitsz.aircraftwar.server.session.NicknameTest#trimSpaces")
    void normalizesEdgeSpacesButRejectsInternalSpaces(int codePoint) throws Exception {
        String space = Character.toString(codePoint);
        var response = success("{\"nickname\":\"" + space + "飞行员_Aa09" + space + "\"}");
        assertThat(service.validate(response.get("accessToken").textValue()).orElseThrow().nickname()).isEqualTo("飞行员_Aa09");
        reject(post("/api/v1/sessions").contentType("application/json")
                .content(("{\"nickname\":\"A" + space + "B\"}").getBytes(StandardCharsets.UTF_8)), 400, "INVALID_NICKNAME");
    }

    @ParameterizedTest
    @ValueSource(ints = {1023, 1024, 1025})
    void measuresActualPaddedBytes(int length) throws Exception {
        String body = "{\"nickname\":\"A\"}" + " ".repeat(length - 16);
        if (length <= 1024) {
            success(body);
        } else {
            reject(post("/api/v1/sessions").contentType("application/json").content(body), 413, "REQUEST_TOO_LARGE");
        }
    }

    @Test
    void countsUtf8AndEscapedJsonBeforeDecoding() throws Exception {
        String utf8 = "{\"nickname\":\"飞\"}" + " ".repeat(1007);
        assertThat(utf8).hasSize(1023);
        assertThat(utf8.getBytes(StandardCharsets.UTF_8)).hasSize(1025);
        reject(post("/api/v1/sessions").contentType("application/json").content(utf8.getBytes(StandardCharsets.UTF_8)), 413, "REQUEST_TOO_LARGE");
        String unicode = "{\"nickname\":\"飞\"}" + " ".repeat(1006);
        success(unicode);
        String escaped = "{\"nickname\":\"\\u98de\"}" + " ".repeat(1006);
        reject(post("/api/v1/sessions").contentType("application/json").content(escaped), 413, "REQUEST_TOO_LARGE");
    }

    @Test
    void rejectsMalformedUtf8InsteadOfReplacingCharacters() throws Exception {
        byte[] bytes = "{\"nickname\":\"A\"}".getBytes(StandardCharsets.UTF_8);
        bytes[13] = (byte) 0xff;
        reject(post("/api/v1/sessions").contentType("application/json").content(bytes), 400, "INVALID_REQUEST");
    }

    @ParameterizedTest
    @MethodSource("unsupportedTypes")
    void rejectsUnsupportedMediaTypes(String type) throws Exception {
        var request = post("/api/v1/sessions").content("{\"nickname\":\"A\"}");
        if (type != null) {
            request.header("Content-Type", type);
        }
        reject(request, 415, "UNSUPPORTED_MEDIA_TYPE");
    }

    static Stream<String> unsupportedTypes() {
        return Stream.of(null, "text/plain", "application/problem+json", "application/json;charset=UTF-16",
                "application/json;charset=unknown-charset", "not a media type");
    }

    @Test
    void acceptsExplicitUtf8Charset() throws Exception {
        http.perform(post("/api/v1/sessions").contentType("application/json;charset=UTF-8")
                        .content("{\"nickname\":\"A\"}"))
                .andExpect(status().isCreated());
        assertThat(store.storedCount()).isEqualTo(1);
    }

    @Test
    void appliesSizeMediaJsonNicknameCapacityPriorityAndSafeErrors() throws Exception {
        service.create("first");
        service.create("second");
        reject(post("/api/v1/sessions").contentType("text/plain").content("!".repeat(1025)), 413, "REQUEST_TOO_LARGE");
        reject(post("/api/v1/sessions").contentType("application/json").content("!".repeat(1025)), 413, "REQUEST_TOO_LARGE");
        reject(post("/api/v1/sessions").contentType("application/json")
                .content("{\"nickname\":\"\\n\"}" + " ".repeat(1025)), 413, "REQUEST_TOO_LARGE");
        reject(post("/api/v1/sessions").contentType("text/plain").content("!"), 415, "UNSUPPORTED_MEDIA_TYPE");
        reject(post("/api/v1/sessions").contentType("application/json").content("{\"nickname\":42}"), 400, "INVALID_REQUEST");
        reject(post("/api/v1/sessions").contentType("application/json").content("{\"nickname\":\"sensitive-value\\n\"}"), 400, "INVALID_NICKNAME");
        reject(post("/api/v1/sessions").contentType("application/json").content("{\"nickname\":\"A\"}"), 503, "SESSION_CAPACITY_EXCEEDED");
    }

    private JsonNode success(String body) throws Exception {
        int before = store.storedCount();
        var response = http.perform(post("/api/v1/sessions").contentType("application/json")
                        .content(body.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isCreated()).andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse();
        assertThat(store.storedCount()).isEqualTo(before + 1);
        return json.readTree(response.getContentAsByteArray());
    }

    private void reject(MockHttpServletRequestBuilder request, int statusCode, String code) throws Exception {
        int before = store.storedCount();
        var response = http.perform(request).andExpect(status().is(statusCode))
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn().getResponse();
        JsonNode error = json.readTree(response.getContentAsByteArray());
        assertThat(error.size()).isEqualTo(2);
        assertThat(error.get("code").textValue()).isEqualTo(code);
        assertThat(error.get("message").isTextual()).isTrue();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("sensitive-value", "Exception", "stackTrace", "accessToken");
        assertThat(store.storedCount()).isEqualTo(before);
    }
}
