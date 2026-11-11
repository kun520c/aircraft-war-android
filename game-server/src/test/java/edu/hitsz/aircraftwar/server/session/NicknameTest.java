package edu.hitsz.aircraftwar.server.session;

import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NicknameTest {
    @ParameterizedTest
    @ValueSource(strings = {"A", "z", "0", "_", "汉", "𠮷", "飞行员_A01", "abcdefghijklmnopqrst", "  飞行员  "})
    void acceptsOneToTwentyCodePoints(String raw) {
        assertThat(Nickname.normalize(raw)).isEqualTo(raw.strip());
    }

    @Test
    void countsSupplementaryHanByCodePoint() {
        String twenty = "𠮷".repeat(20);
        assertThat(twenty).hasSize(40);
        assertThat(Nickname.normalize(twenty)).isEqualTo(twenty);
        rejects("𠮷".repeat(21));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "abcdefghijklmnopqrstu", "\ud800", "\udc00", "A\ud800B"})
    void rejectsInvalidLengthAndUnpairedSurrogates(String raw) {
        rejects(raw);
    }

    @ParameterizedTest
    @MethodSource("disallowedCharacters")
    void rejectsEmojiSymbolsAndOtherScripts(String raw) {
        rejects(raw);
    }

    static Stream<String> disallowedCharacters() {
        return Stream.of("🚀", "🚀".repeat(20), "🚀".repeat(21), "e\u0301", "e\u0301".repeat(10),
                "e\u0301".repeat(11), "A-B", "A.B", "A!", "Ａ", "１", "é", "ひ", "한", "А",
                "⼀", "々", "〇", "飞\ufe0f", "A\u200b", "A\u200d", "\ufeffA");
    }

    @Test
    void rejectsEveryUnpairedSurrogate() {
        IntStream.rangeClosed(Character.MIN_SURROGATE, Character.MAX_SURROGATE).forEach(codeUnit -> {
            String surrogate = Character.toString(codeUnit);
            rejects(surrogate + "A");
            rejects("A" + surrogate + "B");
            rejects("A" + surrogate);
        });
    }

    @ParameterizedTest
    @MethodSource("trimSpaces")
    void trimsProtocolSpacesButRejectsThemInside(int codePoint) {
        String space = Character.toString(codePoint);
        assertThat(Nickname.normalize(space + "飞行员_Aa09" + space)).isEqualTo("飞行员_Aa09");
        rejects("A" + space + "B");
        rejects(space.repeat(3));
    }

    @Test
    void spaceCharExactlyMatchesProtocolSet() {
        assertThat(IntStream.rangeClosed(0, Character.MAX_CODE_POINT).filter(Character::isSpaceChar).toArray())
                .containsExactly(trimSpaces().sorted().toArray());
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
