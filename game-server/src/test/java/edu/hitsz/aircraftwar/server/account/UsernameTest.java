package edu.hitsz.aircraftwar.server.account;

import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UsernameTest {

    @ParameterizedTest
    @ValueSource(strings = {"Abc1", "Pilot_01", "A___", "a1234567890123456789012345678901"})
    void normalizesValidAsciiNames(String raw) {
        assertThat(Username.normalize(raw)).isEqualTo(raw.toLowerCase(Locale.ROOT));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "abc", "a12345678901234567890123456789012", " Pilot", "Pilot ",
            "1pilot", "_pilot", "pi lot", "pil\nt", "中文账号", "Ｐilot", "Pİlot", "Pılot", "Pilót",
            "Pil\ud800", "a'bcd", "abcd\n"})
    void rejectsInvalidNamesWithoutTrimming(String raw) {
        assertThatThrownBy(() -> Username.normalize(raw)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void normalizationIsIndependentOfTurkishDefaultLocale() {
        Locale previous = Locale.getDefault();

        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));

            assertThat(Username.normalize("PILOT_I")).isEqualTo("pilot_i");
        } finally {
            Locale.setDefault(previous);
        }
    }
}
