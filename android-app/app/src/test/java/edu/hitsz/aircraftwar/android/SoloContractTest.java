package edu.hitsz.aircraftwar.android;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.difficulty.AbstractDifficultyRules;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.WorldEventType;
import edu.hitsz.aircraftwar.core.world.WorldView;
import org.junit.Test;

import static org.junit.Assert.*;

public class SoloContractTest {
    @Test public void eachMenuChoiceStartsAnIndependentPlayableWorld() {
        for (Difficulty difficulty : Difficulty.values()) {
            CoreWorld world = new CoreWorld(42);
            AbstractDifficultyRules rules = AbstractDifficultyRules.create(difficulty);
            assertSame(difficulty, rules.difficulty());
            world.useDifficulty(rules);
            WorldView initial = world.view();
            world.moveHero(180, 650);
            world.startDash();
            WorldView moving = world.step();
            assertEquals(40, LogicField.STEP_MILLIS);
            assertEquals(1, moving.getTick());
            assertEquals(180, moving.getHero().getLocationX());
            assertTrue(moving.getHeroStatus().isDashing());
            assertEquals(0, initial.getTick());
            world.setPaused(true);
            assertEquals(moving.getTick(), world.step().getTick());
            world.setPaused(false);
            assertEquals(2, world.step().getTick());

            CoreWorld next = new CoreWorld(43);
            next.useDifficulty(AbstractDifficultyRules.create(difficulty));
            // 布置致命伤以检验终局事件只属于致死的那一步。
            next.addEnemyBullet(next.view().getHero().getLocationX(), next.view().getHero().getLocationY(),
                    0, 0, Integer.MAX_VALUE);
            WorldView ended = next.step();
            assertTrue(ended.isGameOver());
            assertTrue(ended.getEvents().stream().anyMatch(e -> e.getType() == WorldEventType.GAME_OVER));
            assertTrue(next.view().getEvents().isEmpty());
            assertTrue(next.step().getEvents().isEmpty());
        }
    }
}
