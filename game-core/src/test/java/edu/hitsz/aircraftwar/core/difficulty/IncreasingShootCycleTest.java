package edu.hitsz.aircraftwar.core.difficulty;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class IncreasingShootCycleTest {
    // 算法样例，非困难模式候选/默认配置。
    @ParameterizedTest
    @CsvSource({"0, 7", "1, 10", "2, 13", "3, 16", "4, 19", "5, 20", "6, 20", "2147483647, 20"})
    void returnsExplicitCyclesAndSaturates(int step, int expected) {
        assertEquals(expected, new IncreasingShootCycle(7, 3, 20).cycle(step));
    }

    @ParameterizedTest
    @CsvSource({"0,1,10", "-1,1,10", "1,0,10", "1,-1,10", "2,1,1", "1,1,0", "1,1,-1"})
    void rejectsInvalidParameters(int initial, int increment, int maximum) {
        assertThrows(IllegalArgumentException.class, () -> new IncreasingShootCycle(initial, increment, maximum));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, Integer.MIN_VALUE})
    void rejectsNegativeStep(int step) {
        assertThrows(IllegalArgumentException.class, () -> new IncreasingShootCycle(7, 3, 20).cycle(step));
    }

    @Test
    void largeProductsAndSumsDoNotWrap() {
        ShootCycleRule sum = new IncreasingShootCycle(2_147_483_640, 5, Integer.MAX_VALUE);
        assertEquals(2_147_483_640, sum.cycle(0));
        assertEquals(2_147_483_645, sum.cycle(1));
        assertEquals(2_147_483_647, sum.cycle(2));
        ShootCycleRule product = new IncreasingShootCycle(1, Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(2_147_483_647, product.cycle(Integer.MAX_VALUE));
    }

    @Test
    void equalInitialAndMaximumStayPositiveAndConstant() {
        ShootCycleRule rule = new IncreasingShootCycle(1, Integer.MAX_VALUE, 1);
        assertEquals(1, rule.cycle(0));
        assertEquals(1, rule.cycle(Integer.MAX_VALUE));
    }

    @Test
    void isMonotoneAcrossNormalAndExtremeSteps() {
        ShootCycleRule rule = new IncreasingShootCycle(7, 3, 20);
        int previous = 0;
        for (int step : new int[] {0, 1, 2, 3, 4, 5, 6, 1000, Integer.MAX_VALUE}) {
            int current = rule.cycle(step);
            assertTrue(current >= previous && current > 0 && current <= 20);
            previous = current;
        }
    }
}
