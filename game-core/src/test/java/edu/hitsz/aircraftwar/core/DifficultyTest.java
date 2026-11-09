package edu.hitsz.aircraftwar.core;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DifficultyTest {
    @ParameterizedTest
    @CsvSource({"EASY, false", "MEDIUM, true", "HARD, true"})
    void preservesDesktopBossEligibility(Difficulty difficulty, boolean bossEnabled) {
        assertEquals(bossEnabled, difficulty.isBossEnabled());
    }
}
