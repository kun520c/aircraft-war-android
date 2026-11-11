package edu.hitsz.aircraftwar.core.difficulty;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class DecreasingShootCycleTest {
    @ParameterizedTest
    @CsvSource({"0, 19", "1, 16", "2, 13", "3, 10", "4, 7", "5, 7", "2147483647, 7"})
    void returnsExplicitCyclesAndSaturates(int step, int expected) {
        assertEquals(expected, new DecreasingShootCycle(19, 3, 7).cycle(step));
    }

    @ParameterizedTest
    @CsvSource({"0,1,1", "-1,1,1", "10,0,1", "10,-1,1", "10,1,0", "10,1,-1", "10,1,11"})
    void rejectsInvalidParameters(int initial, int decrement, int minimum) {
        assertThrows(IllegalArgumentException.class, () -> new DecreasingShootCycle(initial, decrement, minimum));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, Integer.MIN_VALUE})
    void rejectsNegativeStep(int step) {
        assertThrows(IllegalArgumentException.class, () -> new DecreasingShootCycle(19, 3, 7).cycle(step));
    }

    @Test
    void largeProductsDoNotWrap() {
        ShootCycleRule rule = new DecreasingShootCycle(Integer.MAX_VALUE, 1_073_741_824, 3);
        assertEquals(2_147_483_647, rule.cycle(0));
        assertEquals(1_073_741_823, rule.cycle(1));
        assertEquals(3, rule.cycle(2));
        assertEquals(3, rule.cycle(Integer.MAX_VALUE));
        assertEquals(1, new DecreasingShootCycle(Integer.MAX_VALUE, Integer.MAX_VALUE, 1)
                .cycle(Integer.MAX_VALUE));
    }

    @Test
    void equalInitialAndMinimumAndOvershootingRemainAtTheFloor() {
        assertEquals(1, new DecreasingShootCycle(1, Integer.MAX_VALUE, 1).cycle(0));
        assertEquals(1, new DecreasingShootCycle(1, Integer.MAX_VALUE, 1).cycle(Integer.MAX_VALUE));
        assertEquals(7, new DecreasingShootCycle(19, 5, 7).cycle(3));
    }

    @Test
    void isMonotoneAcrossNormalAndExtremeSteps() {
        ShootCycleRule rule = new DecreasingShootCycle(19, 3, 7);
        int previous = Integer.MAX_VALUE;
        for (int step : new int[] {0, 1, 2, 3, 4, 5, 6, 1000, Integer.MAX_VALUE}) {
            int current = rule.cycle(step);
            assertTrue(current <= previous && current >= 7);
            previous = current;
        }
    }
}
