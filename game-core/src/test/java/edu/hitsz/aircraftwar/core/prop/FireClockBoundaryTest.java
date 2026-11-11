package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FireClockBoundaryTest {
    private static final long DURATION = 8_000_000_000L;

    @Test
    void nanoTimeWraparoundDoesNotExpireFireEarly() {
        long start = Long.MAX_VALUE - 100;
        AtomicLong clock = new AtomicLong(start);
        CoreWorld world = armed(clock);
        clock.set(start + 1);
        assertEquals(4, world.step().getHeroBullets().size());
        clock.set(start + 101);
        assertEquals(7, world.step().getHeroBullets().size());
        clock.set(start + DURATION - 1);
        assertEquals(10, world.step().getHeroBullets().size());
        clock.set(start + DURATION);
        assertEquals(11, world.step().getHeroBullets().size());
    }

    @Test
    void aBackwardReadingCannotIncreaseTheRemainingDurationOnPause() {
        AtomicLong clock = new AtomicLong(0);
        CoreWorld world = armed(clock);
        clock.set(3_000_000_000L);
        assertEquals(4, world.step().getHeroBullets().size());
        clock.set(1_000_000_000L);
        world.setPaused(true);
        clock.set(100_000_000_000L);
        world.setPaused(false);
        clock.set(105_000_000_000L);
        assertEquals(5, world.step().getHeroBullets().size());
    }

    @Test
    void clockCannotBeReplacedAfterPlayStarts() {
        AtomicLong clock = new AtomicLong(0);
        CoreWorld world = armed(clock);
        assertThrows(IllegalStateException.class, () -> world.setTimeSource(() -> Long.MAX_VALUE));
        assertEquals(4, world.step().getHeroBullets().size());
    }

    private static CoreWorld armed(AtomicLong clock) {
        CoreWorld world = new CoreWorld(1L);
        world.setTimeSource(clock::get);
        world.setHeroShootCycle(1);
        world.placeProp(PropSimpleFactory.Type.FIRE, 256, 685);
        assertEquals(1, world.step().getHeroBullets().size());
        return world;
    }
}
