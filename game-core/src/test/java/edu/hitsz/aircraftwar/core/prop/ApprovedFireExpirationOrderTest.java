package edu.hitsz.aircraftwar.core.prop;

import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory.Type;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.EntityView;
import edu.hitsz.aircraftwar.core.world.WorldView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

/** M10 正式冻结的玩法边界。假时钟不随逻辑步自动前进，不使用 sleep。 */
class ApprovedFireExpirationOrderTest {
    @ParameterizedTest
    @CsvSource({
            "FIRE,7999999999,3", "FIRE,8000000000,1", "FIRE,8000000001,1",
            "SUPER_FIRE,7999999999,20", "SUPER_FIRE,8000000000,1", "SUPER_FIRE,8000000001,1"
    })
    void expirationIsCheckedBeforeTheShotDueInThisStep(Type type, long nanos, int expectedShots) {
        AtomicLong clock = new AtomicLong();
        CoreWorld world = armed(clock, type, 2);
        clock.set(nanos);
        WorldView shot = world.step();
        assertEquals(2, shot.getTick());
        assertEquals(expectedShots, shot.getHeroBullets().size());
        EntityView first = shot.getHeroBullets().get(0);
        assertEquals(30, first.getPower());
        if (expectedShots == 1) {
            assertStraightAndMoved(first);
        } else if (expectedShots == 3) {
            assertEquals(234, first.getLocationX());
            assertEquals(678, first.getLocationY());
        } else {
            assertEquals(260, first.getLocationX());
            assertEquals(682, first.getLocationY());
        }
        // 公开快照没有速度字段，用下一步的实际位移验证弹道继续保持。
        EntityView moved = world.step().getHeroBullets().get(0);
        assertEquals(expectedShots == 1 ? 256 : expectedShots == 3 ? 232 : 264, moved.getLocationX());
        assertEquals(expectedShots == 20 ? 681 : 673, moved.getLocationY());
    }

    @ParameterizedTest
    @EnumSource(value = Type.class, names = {"FIRE", "SUPER_FIRE"})
    void pauseSavesFiveSecondsAndResumeExpiresBeforeTheDueShot(Type type) {
        AtomicLong clock = new AtomicLong();
        CoreWorld world = armed(clock, type, 2);
        clock.set(3_000_000_000L);
        world.setPaused(true);
        clock.set(100_000_000_000L);
        for (int i = 0; i < 20; i++) {
            assertEquals(1, world.step().getTick());
            assertTrue(world.view().getHeroBullets().isEmpty());
        }
        world.setPaused(false);
        clock.set(104_999_999_999L);
        int enhanced = type == Type.FIRE ? 3 : 20;
        assertEquals(enhanced, world.step().getHeroBullets().size());
        world.setHeroShootCycle(1);
        clock.set(105_000_000_000L);
        WorldView expired = world.step();
        assertEquals(enhanced + 1, expired.getHeroBullets().size());
        assertStraightAndMoved(expired.getHeroBullets().get(enhanced));
    }

    @ParameterizedTest
    @EnumSource(value = Type.class, names = {"FIRE", "SUPER_FIRE"})
    void pickingUpTheSameFireAgainRefreshesAFullEightSeconds(Type type) {
        AtomicLong clock = new AtomicLong();
        CoreWorld world = armed(clock, type, 1000);
        clock.set(7_000_000_000L);
        world.placeProp(type, 256, 685);
        assertTrue(world.step().getHeroBullets().isEmpty());
        world.setHeroShootCycle(1);
        int enhanced = type == Type.FIRE ? 3 : 20;
        clock.set(8_000_000_000L);
        assertEquals(enhanced, world.step().getHeroBullets().size());
        clock.set(14_999_999_999L);
        assertEquals(enhanced * 2, world.step().getHeroBullets().size());
        clock.set(15_000_000_000L);
        WorldView expired = world.step();
        assertEquals(enhanced * 2 + 1, expired.getHeroBullets().size());
        assertStraightAndMoved(expired.getHeroBullets().get(enhanced * 2));
    }

    @Test
    void expiringOneWorldDoesNotExpireOrAdvanceAnother() {
        AtomicLong firstClock = new AtomicLong();
        AtomicLong secondClock = new AtomicLong();
        CoreWorld first = armed(firstClock, Type.SUPER_FIRE, 2);
        CoreWorld second = armed(secondClock, Type.SUPER_FIRE, 2);
        firstClock.set(8_000_000_000L);
        assertEquals(1, first.step().getHeroBullets().size());
        assertEquals(1, second.getElapsedTicks());
        secondClock.set(7_999_999_999L);
        assertEquals(20, second.step().getHeroBullets().size());
        second.setHeroShootCycle(1);
        secondClock.set(8_000_000_000L);
        assertEquals(21, second.step().getHeroBullets().size());
        assertEquals(1, first.view().getHeroBullets().size());
    }

    @Test
    void pausedStepsDoNotReadTheClock() {
        AtomicLong now = new AtomicLong();
        int[] reads = {0};
        CoreWorld world = new CoreWorld(1L);
        world.setTimeSource(() -> { reads[0]++; return now.get(); });
        world.placeProp(Type.SUPER_FIRE, 256, 685);
        world.step();
        world.setPaused(true);
        int before = reads[0];
        now.set(100_000_000_000L);
        for (int i = 0; i < 20; i++) { world.step(); }
        assertEquals(before, reads[0]);
    }

    private static CoreWorld armed(AtomicLong clock, Type type, int cycle) {
        CoreWorld world = new CoreWorld(1L);
        world.setTimeSource(clock::get);
        world.setHeroShootCycle(cycle);
        world.placeProp(type, 256, 685);
        assertTrue(world.step().getHeroBullets().isEmpty());
        return world;
    }

    private static void assertStraightAndMoved(EntityView bullet) {
        assertEquals(256, bullet.getLocationX());
        assertEquals(678, bullet.getLocationY());
    }
}
