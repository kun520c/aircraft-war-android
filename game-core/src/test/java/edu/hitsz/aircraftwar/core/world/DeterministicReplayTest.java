package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.factory.PropSimpleFactory;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 同一配置、种子、输入和随机调用顺序会得到同一条轨迹。
 * 这只覆盖单机回放，不是双人网络锁步。
 */
class DeterministicReplayTest {
    @Test
    void sameSeedAndInputsReplayEntityStateNotOnlyTheScore() {
        List<String> first = play(11L);
        List<String> second = play(11L);
        assertEquals(first, second);
        assertTrue(first.get(first.size() - 2).contains("over"));
        assertTrue(first.get(first.size() - 1).contains("tick="));

        CoreWorld idle = new CoreWorld(11L);
        assertEquals(0, idle.getElapsedTicks());
        assertEquals(1000, idle.view().getHero().getHp());
        assertTrue(play(11L).equals(first));
    }

    @Test
    void closedLoopCoversMoveKillDropBossAndGameOver() {
        List<String> trace = play(11L);
        assertTrue(trace.get(0).contains("hero=180,620"));
        assertTrue(trace.get(1).contains("score=10"));
        assertTrue(trace.get(2).contains("props=1"));
        assertTrue(trace.get(3).contains("props=0"));
        assertTrue(trace.get(4).contains("BOSS_DEFEATED"));
        assertTrue(trace.get(5).contains("over"));
        assertTrue(trace.get(6).contains("events=0"));
    }

    @Test
    void previousSnapshotKeepsPropsScoreAndEvents() {
        CoreWorld world = new CoreWorld(11L);
        world.setPropDropProbability(1);
        world.moveHero(180, 620);
        world.addMobEnemy(40, 40, 0, 0, 10);
        world.addHeroBullet(40, 40, 0, 0, 10);
        world.placeProp(PropSimpleFactory.Type.BLOOD, 220, 300);
        WorldView before = world.view();
        WorldView after = world.step();

        world.moveHero(220, 306);
        world.addMobEnemy(40, 40, 0, 0, 10);
        world.addHeroBullet(40, 40, 0, 0, 10);
        WorldView collected = world.step();
        assertEquals(20, collected.getScore());
        assertTrue(collected.getProps().isEmpty());
        assertEquals(List.of(new WorldEvent(2, 2, WorldEventType.BULLET_HIT),
                WorldEvent.propCollected(3, 2, EntityKind.BLOOD_SUPPLY)), collected.getEvents());

        assertEquals(0, before.getTick());
        assertEquals(0, before.getScore());
        assertEquals(1, before.getEnemies().size());
        assertEquals(40, before.getEnemies().get(0).getLocationY());
        assertTrue(before.getEvents().isEmpty());
        assertEquals(1, before.getProps().size());
        assertEquals(300, before.getProps().get(0).getLocationY());
        assertEquals(1, after.getTick());
        assertEquals(10, after.getScore());
        assertTrue(after.getEnemies().isEmpty());
        assertEquals(1, after.getProps().size());
        assertEquals(303, after.getProps().get(0).getLocationY());
        assertEquals(List.of(new WorldEvent(1, 1, WorldEventType.BULLET_HIT)), after.getEvents());
    }

    private static List<String> play(long seed) {
        CoreWorld world = new CoreWorld(seed);
        world.setTimeSource(() -> 0L);
        world.setPropDropProbability(1);
        List<String> trace = new ArrayList<String>();
        world.moveHero(180, 620);
        trace.add(capture(world.view()));

        world.addMobEnemy(40, 40, 0, 0, 10);
        world.addHeroBullet(40, 40, 0, 0, 10);
        trace.add(capture(world.step()));

        world.placeEliteEnemy(200, 200, 15);
        world.addHeroBullet(200, 210, 0, 0, 20);
        WorldView dropped = world.step();
        trace.add(capture(dropped));
        EntityView prop = dropped.getProps().get(0);
        world.moveHero(prop.getLocationX(), prop.getLocationY() + 3);
        trace.add(capture(world.step()));

        world.placeBossEnemy(256, 400, 30);
        world.addHeroBullet(256, 400, 0, 0, 40);
        trace.add(capture(world.step()));

        int heroX = world.view().getHero().getLocationX();
        int heroY = world.view().getHero().getLocationY();
        world.addEnemyBullet(heroX, heroY, 0, 0, 5000);
        trace.add(capture(world.step()));
        trace.add(capture(world.step()));
        return trace;
    }

    private static String capture(WorldView view) {
        HeroStatusView status = view.getHeroStatus();
        StringBuilder builder = new StringBuilder();
        builder.append("tick=").append(view.getTick());
        builder.append(";score=").append(view.getScore());
        builder.append(";hero=").append(view.getHero().getLocationX())
                .append(',').append(view.getHero().getLocationY());
        builder.append(";hp=").append(view.getHero().getHp())
                .append('/').append(view.getHero().getMaxHp());
        builder.append(";level=").append(status.getLevel());
        builder.append(";exp=").append(status.getExperience());
        builder.append(view.isGameOver() ? ";over" : ";playing");
        append(builder, "enemies", view.getEnemies());
        append(builder, "heroBullets", view.getHeroBullets());
        append(builder, "enemyBullets", view.getEnemyBullets());
        append(builder, "props", view.getProps());
        if (view.getBoss() == null) {
            builder.append(";boss=none");
        } else {
            builder.append(";boss=").append(view.getBoss().getHp())
                    .append('@').append(view.getBoss().getLocationX())
                    .append(',').append(view.getBoss().getLocationY());
        }
        builder.append(";events=");
        builder.append(view.getEvents().size());
        for (WorldEvent event : view.getEvents()) {
            builder.append(event.getType()).append('#').append(event.getEventId());
        }
        return builder.toString();
    }

    private static void append(StringBuilder builder, String name, List<EntityView> entities) {
        builder.append(';').append(name).append('=').append(entities.size());
        for (EntityView entity : entities) {
            builder.append(entity.getKind()).append('@');
            builder.append(entity.getLocationX()).append(',');
            builder.append(entity.getLocationY()).append(',');
            builder.append(entity.getHp()).append('/');
            builder.append(entity.isValid());
        }
    }
}
