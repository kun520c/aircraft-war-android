package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.difficulty.EasyDifficultyRules;
import edu.hitsz.aircraftwar.core.difficulty.MediumDifficultyRules;
import edu.hitsz.aircraftwar.core.difficulty.HardDifficultyRules;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class HeroStatusViewTest {
    @ParameterizedTest
    @ValueSource(strings = {"manual", "easy", "medium", "hard"})
    void initialStatusCopiesRealHeroValuesIncludingConfiguredBloodCap(String mode) {
        CoreWorld world = new CoreWorld(1L);
        if (mode.equals("easy")) world.useDifficulty(new EasyDifficultyRules());
        if (mode.equals("medium")) world.useDifficulty(new MediumDifficultyRules());
        if (mode.equals("hard")) world.useDifficulty(new HardDifficultyRules());
        HeroStatusView status = world.view().getHeroStatus();
        assertNotNull(status);
        assertEquals(0, status.getLevel());
        assertEquals(0, status.getExperience());
        assertEquals(20, status.getExperienceToNextLevel());
        assertEquals(30, status.getPower());
        assertFalse(status.isDashing());
        assertFalse(status.isInvincible());
        assertFalse(status.isPreRestoreInvincible());
        assertEquals(0, status.getDashTicks());
        assertEquals(6, status.getDashDuration());
        assertEquals(0, status.getCooldownTicks());
        assertEquals(125, status.getCooldownDuration());
        assertEquals(world.view().getHero().getHp().intValue(), status.getBloodCap());
        assertNull(world.view().getHero().getPower()); // 英雄威力只有 HUD 一个明确来源。
        assertEquals(status, world.step().getHeroStatus());
    }

    @Test
    void experienceWithoutLevelUpIsVisibleThroughPublicSnapshot() {
        CoreWorld world = new CoreWorld(1L);
        arrangeMobKills(world, 3);
        HeroStatusView status = world.step().getHeroStatus();
        assertEquals(0, status.getLevel());
        assertEquals(6, status.getExperience());
        assertEquals(20, status.getExperienceToNextLevel());
        assertEquals(30, status.getPower());
    }

    @Test
    void oneLevelUpChangesPowerAndCooldownButNotStartingBloodCap() {
        CoreWorld world = new CoreWorld(1L);
        world.setHeroHitPoints(800);
        arrangeMobKills(world, 10);
        WorldView view = world.step();
        HeroStatusView status = view.getHeroStatus();
        assertEquals(1, status.getLevel());
        assertEquals(0, status.getExperience());
        assertEquals(30, status.getExperienceToNextLevel());
        assertEquals(33, status.getPower());
        assertEquals(120, status.getCooldownDuration());
        assertEquals(800, status.getBloodCap());
        assertEquals(860, view.getHero().getMaxHp());
        assertEquals(300, view.getScore());
    }

    @Test
    void multipleLevelUpsInOneFramePublishFinalLevelAndRemainder() {
        CoreWorld world = new CoreWorld(1L);
        arrangeMobKills(world, 46); // 92经验：20 + 30 + 40，剩余2。
        WorldView view = world.step();
        HeroStatusView status = view.getHeroStatus();
        assertEquals(3, status.getLevel());
        assertEquals(2, status.getExperience());
        assertEquals(50, status.getExperienceToNextLevel());
        assertEquals(39, status.getPower());
        assertEquals(110, status.getCooldownDuration());
        assertEquals(1000, status.getBloodCap());
        assertEquals(1180, view.getHero().getMaxHp());
        assertEquals(1060, view.getScore());
    }

    @Test
    void upgradedPowerAppliesToNextShotWithoutChangingEarlierBulletsOrViews() {
        CoreWorld world = new CoreWorld(1L);
        world.setHeroShootCycle(1);
        arrangeMobKills(world, 10);
        WorldView leveled = world.step();
        assertEquals(33, leveled.getHeroStatus().getPower());
        assertEquals(30, leveled.getHeroBullets().get(0).getPower());
        WorldView next = world.step();
        assertEquals(30, next.getHeroBullets().get(0).getPower());
        assertEquals(33, next.getHeroBullets().get(1).getPower());
        assertEquals(1, leveled.getHeroBullets().size());
    }

    @Test
    void dashStartAndEachActiveStepPublishRemainingTicks() {
        CoreWorld world = new CoreWorld(1L);
        world.startDash();
        HeroStatusView start = world.view().getHeroStatus();
        assertTrue(start.isDashing());
        assertTrue(start.isInvincible());
        assertFalse(start.isPreRestoreInvincible());
        assertEquals(6, start.getDashTicks());
        for (int tick = 1; tick < 6; tick++) {
            WorldView view = world.step();
            assertEquals(6 - tick, view.getHeroStatus().getDashTicks());
            assertTrue(view.getHeroStatus().isDashing());
            assertTrue(view.getHeroStatus().isInvincible());
            assertEquals(685 - 25 * tick, view.getHero().getLocationY());
        }
        HeroStatusView ended = world.step().getHeroStatus();
        assertEquals(0, ended.getDashTicks());
        assertFalse(ended.isDashing());
        assertTrue(ended.isInvincible());
        assertTrue(ended.isPreRestoreInvincible());
        assertEquals(0, ended.getCooldownTicks());
        assertEquals(6, start.getDashTicks());
    }

    @Test
    void preRestoreWindowEndsWhenPositionReturnsButInvincibilityContinues() {
        CoreWorld world = new CoreWorld(1L);
        world.moveHero(200, 600);
        world.startDash();
        advance(world, 6);
        WorldView before = world.step();
        assertEquals(450, before.getHero().getLocationY());
        assertTrue(before.getHeroStatus().isPreRestoreInvincible());
        WorldView restored = world.step();
        assertEquals(200, restored.getHero().getLocationX());
        assertEquals(600, restored.getHero().getLocationY());
        assertFalse(restored.getHeroStatus().isPreRestoreInvincible());
        assertTrue(restored.getHeroStatus().isInvincible());
        assertEquals(0, restored.getHeroStatus().getCooldownTicks());
        assertTrue(before.getHeroStatus().isPreRestoreInvincible());
    }

    @Test
    void cooldownBeginsOnInvincibilityEndAndThenDecreases() {
        CoreWorld world = new CoreWorld(1L);
        world.startDash();
        advance(world, 11);
        assertTrue(world.view().getHeroStatus().isInvincible());
        assertEquals(0, world.view().getHeroStatus().getCooldownTicks());
        HeroStatusView started = world.step().getHeroStatus();
        assertFalse(started.isInvincible());
        assertEquals(125, started.getCooldownTicks());
        assertEquals(124, world.step().getHeroStatus().getCooldownTicks());
        advance(world, 124);
        assertEquals(0, world.view().getHeroStatus().getCooldownTicks());
        world.startDash();
        assertEquals(6, world.view().getHeroStatus().getDashTicks());
    }

    @Test
    void upgradeDuringCooldownPreservesRemainingTimerAndChangesFutureDuration() {
        CoreWorld world = new CoreWorld(1L);
        world.startDash();
        advance(world, 12);
        arrangeMobKills(world, 10);
        HeroStatusView status = world.step().getHeroStatus();
        assertEquals(124, status.getCooldownTicks());
        assertEquals(120, status.getCooldownDuration());
        // 这是原有语义，不将剩余值夹到升级后新的总时长。
        assertEquals(123, world.step().getHeroStatus().getCooldownTicks());
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 7, 13})
    void pauseFreezesEveryHudPhase(int ticks) {
        CoreWorld world = new CoreWorld(1L);
        world.startDash();
        advance(world, ticks);
        world.setPaused(true);
        WorldView before = world.view();
        for (int i = 0; i < 20; i++) {
            world.startDash();
            world.moveHero(20, 20);
            WorldView held = world.step();
            assertEquals(before.getHeroStatus(), held.getHeroStatus());
            assertEquals(before.getHero(), held.getHero());
            assertEquals(before.getTick(), held.getTick());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void gameOverFreezesHudEvenIfBossKillsDuringDash(boolean dashing) {
        CoreWorld world = new CoreWorld(1L);
        if (dashing) {
            world.startDash();
            world.placeBossEnemy(256, 660, 180);
        } else {
            world.addEnemyBullet(256, 685, 0, 0, 5000);
        }
        WorldView death = world.step();
        assertTrue(death.isGameOver());
        for (int i = 0; i < 10; i++) {
            world.startDash();
            world.moveHero(0, 0);
            world.setPaused(true);
            assertEquals(death.getHeroStatus(), world.step().getHeroStatus());
        }
    }

    @Test
    void oldHudSnapshotsAndOtherWorldRemainIndependent() {
        CoreWorld left = new CoreWorld(7L);
        CoreWorld right = new CoreWorld(7L);
        WorldView old = left.view();
        HeroStatusView original = right.view().getHeroStatus();
        arrangeMobKills(left, 10);
        left.startDash();
        HeroStatusView changed = left.step().getHeroStatus();
        assertEquals(original, old.getHeroStatus());
        assertEquals(original, right.step().getHeroStatus());
        assertNotEquals(original, changed);
        assertEquals(0, old.getHeroStatus().getLevel());
        assertFalse(old.getHeroStatus().isDashing());
    }

    @Test
    void hudIsAValueObjectWithOnlyPrivateFinalPrimitiveFields() {
        assertTrue(Modifier.isFinal(HeroStatusView.class.getModifiers()));
        for (Field field : HeroStatusView.class.getDeclaredFields()) {
            assertTrue(Modifier.isPrivate(field.getModifiers()));
            assertTrue(Modifier.isFinal(field.getModifiers()));
            assertTrue(field.getType().isPrimitive(), field.toString());
        }
        HeroStatusView left = new CoreWorld(1L).view().getHeroStatus();
        HeroStatusView right = new CoreWorld(2L).view().getHeroStatus();
        assertEquals(left, right);
        assertEquals(left.hashCode(), right.hashCode());
        assertNotEquals(left, null);
    }

    @Test
    void allLegacyConstructorsRemainUsableAndRepresentMissingHudAsNull() {
        WorldView current = new CoreWorld(1L).view();
        EntityView hero = current.getHero();
        assertNull(new WorldView(hero, Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList()).getHeroStatus());
        assertNull(new WorldView(hero, Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), false).getHeroStatus());
        assertNull(new WorldView(hero, Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), false, Collections.emptyList()).getHeroStatus());
        assertNull(new WorldView(hero, Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), false, Collections.emptyList(), 0, 0,
                Collections.emptyList(), null, Collections.emptyList()).getHeroStatus());
        WorldView complete = new WorldView(hero, Collections.emptyList(), Collections.emptyList(),
                Collections.emptyList(), false, Collections.emptyList(), 0, 0,
                Collections.emptyList(), null, Collections.emptyList(), current.getHeroStatus());
        assertEquals(current.getHeroStatus(), complete.getHeroStatus());
    }

    private static void arrangeMobKills(CoreWorld world, int count) {
        for (int i = 0; i < count; i++) {
            world.addMobEnemy(80, 100, 0, 0, 1);
            world.addHeroBullet(80, 100, 0, 0, 1);
        }
    }

    private static void advance(CoreWorld world, int count) {
        for (int i = 0; i < count; i++) world.step();
    }
}
