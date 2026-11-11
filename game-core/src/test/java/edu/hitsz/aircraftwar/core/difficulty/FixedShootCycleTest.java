package edu.hitsz.aircraftwar.core.difficulty;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class FixedShootCycleTest {
    @ParameterizedTest
    @ValueSource(ints = {1, 14, 20, 24, Integer.MAX_VALUE})
    void preservesConstantCycles(int cycle) {
        ShootCycleRule rule = new FixedShootCycle(cycle);
        assertEquals(cycle, rule.cycle(0));
        assertEquals(cycle, rule.cycle(1));
        assertEquals(cycle, rule.cycle(Integer.MAX_VALUE));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void rejectsNonPositiveCycles(int cycle) {
        assertThrows(IllegalArgumentException.class, () -> new FixedShootCycle(cycle));
    }
}
