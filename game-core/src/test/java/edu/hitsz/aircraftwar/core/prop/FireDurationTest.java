package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import org.junit.jupiter.api.Test;

import java.util.function.LongSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 8 秒来自旧 {@code Game.FIRE_DURATION_NANOS}。
 * M10 已批准射击和到期落在同一时刻时，先读时钟并恢复直射，再射击。
 * 桌面回调未规定该顺序；本轮仅同步批准状态，保留原有8秒测试和断言。
 */
class FireDurationTest {
    private static final long EIGHT_SECONDS = 8_000_000_000L;

    @Test
    void scatterAndCircleLastUntilTheClockReachesEightSeconds() {
        ManualClock clock = new ManualClock();
        CoreWorld fire = world(clock);
        fire.placeProp(PropSimpleFactory.Type.FIRE, 256, 685);
        assertEquals(1, fire.step().getHeroBullets().size());
        assertEquals(4, fire.step().getHeroBullets().size());
        clock.set(EIGHT_SECONDS - 1);
        assertEquals(7, fire.step().getHeroBullets().size());
        clock.set(EIGHT_SECONDS);
        assertEquals(8, fire.step().getHeroBullets().size());

        ManualClock superClock = new ManualClock();
        CoreWorld superFire = world(superClock);
        superFire.placeProp(PropSimpleFactory.Type.SUPER_FIRE, 256, 685);
        assertEquals(1, superFire.step().getHeroBullets().size());
        assertEquals(21, superFire.step().getHeroBullets().size());
        superClock.set(EIGHT_SECONDS);
        assertEquals(22, superFire.step().getHeroBullets().size());
    }

    @Test
    void pauseKeepsTheRemainingTimeAndResumeContinues() {
        ManualClock clock = new ManualClock();
        CoreWorld world = world(clock);
        world.placeProp(PropSimpleFactory.Type.FIRE, 256, 685);
        world.step();
        assertEquals(4, world.step().getHeroBullets().size());

        clock.set(3_000_000_000L);
        world.setPaused(true);
        clock.set(100_000_000_000L);
        world.setPaused(false);
        assertEquals(7, world.step().getHeroBullets().size());
        clock.set(105_000_000_000L - 1);
        assertEquals(10, world.step().getHeroBullets().size());
        clock.set(105_000_000_000L);
        assertEquals(11, world.step().getHeroBullets().size());
    }

    @Test
    void anotherPickupRefreshesTheDurationAndCanReplaceThePattern() {
        ManualClock clock = new ManualClock();
        CoreWorld world = world(clock);
        world.placeProp(PropSimpleFactory.Type.FIRE, 256, 685);
        world.step();
        clock.set(7_000_000_000L);
        world.placeProp(PropSimpleFactory.Type.SUPER_FIRE, 256, 685);
        assertEquals(4, world.step().getHeroBullets().size());
        assertEquals(24, world.step().getHeroBullets().size());
        clock.set(8_000_000_000L);
        assertEquals(44, world.step().getHeroBullets().size());
        clock.set(15_000_000_000L);
        assertEquals(45, world.step().getHeroBullets().size());
    }

    @Test
    void movingTheClockDoesNotChangeStrategyUntilTheWorldReadsIt() {
        ManualClock clock = new ManualClock();
        CoreWorld world = world(clock);
        world.placeProp(PropSimpleFactory.Type.FIRE, 256, 685);
        world.step();
        assertEquals(4, world.step().getHeroBullets().size());
        clock.set(EIGHT_SECONDS);
        clock.set(0);
        assertEquals(7, world.step().getHeroBullets().size());

        clock.set(EIGHT_SECONDS);
        world.setPaused(true);
        clock.set(0);
        world.setPaused(false);
        assertEquals(8, world.step().getHeroBullets().size());
    }

    @Test
    void twoWorldsKeepSeparateFireClocks() {
        ManualClock firstClock = new ManualClock();
        ManualClock secondClock = new ManualClock();
        CoreWorld first = world(firstClock);
        CoreWorld second = world(secondClock);
        first.placeProp(PropSimpleFactory.Type.FIRE, 256, 685);
        second.placeProp(PropSimpleFactory.Type.SUPER_FIRE, 256, 685);
        first.step();
        second.step();
        firstClock.set(EIGHT_SECONDS);
        assertEquals(2, first.step().getHeroBullets().size());
        assertEquals(21, second.step().getHeroBullets().size());
        assertThrows(IllegalArgumentException.class, () -> first.setTimeSource(null));
    }

    private static CoreWorld world(ManualClock clock) {
        CoreWorld world = new CoreWorld(1L);
        world.setTimeSource(clock);
        world.setHeroShootCycle(1);
        return world;
    }

    private static final class ManualClock implements LongSupplier {
        private long now;

        @Override
        public long getAsLong() {
            return now;
        }

        void set(long now) {
            this.now = now;
        }
    }
}
