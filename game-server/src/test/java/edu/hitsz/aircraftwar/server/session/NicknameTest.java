package edu.hitsz.aircraftwar.server.session;

import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NicknameTest {
    @ParameterizedTest
    @ValueSource(strings = {"A", "abcdefghijklmnopqrst", "🚀", "  飞行员  "})
    void acceptsOneToTwentyCodePoints(String raw) {
        assertThat(Nickname.normalize(raw)).isEqualTo(raw.strip());
    }

    @Test
    void countsEmojiAndCombiningCharactersByCodePoint() {
        assertThat(Nickname.normalize("🚀".repeat(20))).isEqualTo("🚀".repeat(20));
        rejects("🚀".repeat(21));
        assertThat(Nickname.normalize("e\u0301".repeat(10))).isEqualTo("e\u0301".repeat(10));
        rejects("e\u0301".repeat(11));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "abcdefghijklmnopqrstu", "\ud800", "\udc00", "A\ud800B"})
    void rejectsInvalidLengthAndUnpairedSurrogates(String raw) {
        rejects(raw);
    }

    @ParameterizedTest
    @MethodSource("trimSpaces")
    void trimsOnlyProtocolSpacesAndPreservesInternalCharacters(int codePoint) {
        String space = Character.toString(codePoint);
        assertThat(Nickname.normalize(space + "Ae\u0301" + space + "B" + space))
                .isEqualTo("Ae\u0301" + space + "B");
        rejects(space.repeat(3));
    }

    static IntStream trimSpaces() {
        return IntStream.concat(IntStream.rangeClosed(0x2000, 0x200a),
                IntStream.of(0x20, 0xa0, 0x1680, 0x2028, 0x2029, 0x202f, 0x205f, 0x3000));
    }

    @ParameterizedTest
    @MethodSource("controlCharacters")
    void rejectsControlsBeforeTrimming(String control) {
        rejects(control + "A");
        rejects("A" + control + "B");
        rejects("A" + control);
    }

    static Stream<String> controlCharacters() {
        return IntStream.of(0, 9, 10, 13, 0x1f, 0x7f, 0x85, 0x9f).mapToObj(Character::toString);
    }

    private static void rejects(String value) {
        assertThatThrownBy(() -> Nickname.normalize(value)).isInstanceOfSatisfying(SessionException.class,
                error -> assertThat(error.error()).isEqualTo(SessionException.Error.INVALID_NICKNAME));
    }
}
