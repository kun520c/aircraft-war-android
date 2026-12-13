package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.difficulty.SharedBattleRules;
import edu.hitsz.aircraftwar.core.entity.*;
import edu.hitsz.aircraftwar.core.factory.BossEnemyFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.junit.jupiter.api.Assertions.*;

class SharedBattleTest {
    private static final UUID A = new UUID(0, 2), B = new UUID(0, 1);
    private static final JoystickDirection UP = JoystickDirection.fromAxes(0, -1);
    private static final JoystickDirection RIGHT = JoystickDirection.fromAxes(1, 0);

    private SharedWorld world(Difficulty difficulty) {
        return SharedWorld.create("battle", List.of(A, B), difficulty, 7);
    }
    private void step(SharedWorld world) { world.step(Map.of(), Map.of()); }
    private void steps(SharedWorld world, int count) { for (int i = 0; i < count; i++) step(world); }

    @Test void offlinePlayerStopsNewInputsAndShotsButExistingBulletsKeepMoving() {
        SharedWorld world = world(Difficulty.MEDIUM);
        steps(world, 19);
        world.step(Map.of(A, UP), Map.of());
        SharedEntityView original = playerShots(world).stream().filter(b -> A.equals(b.getOwnerPlayerId())).findFirst().orElseThrow();
        for (int i = 0; i < 20; i++) world.step(Map.of(A, RIGHT), Map.of(A, UP), Set.of(B));
        assertEquals(170, world.playerView(A).getX());
        assertEquals(685 - 21 * 9.6, world.playerView(A).getY(), 1e-9);
        assertEquals(0, world.playerView(A).getDashTicks());
        List<SharedEntityView> aShots = playerShots(world).stream().filter(b -> A.equals(b.getOwnerPlayerId()))
                .collect(java.util.stream.Collectors.toList());
        assertEquals(1, aShots.size());
        assertEquals(original.getEntityId(), aShots.get(0).getEntityId());
        assertEquals(original.getEntity().getLocationY() - 100, aShots.get(0).getEntity().getLocationY());
        assertTrue(playerShots(world).stream().filter(b -> B.equals(b.getOwnerPlayerId())).count() >= 2);
        world.step(Map.of(A, RIGHT), Map.of(), Set.of(A, B));
        assertEquals(179.6, world.playerView(A).getX(), 1e-9);
    }

    @Test void offlineInFlightBulletKeepsItsKillCredit() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        place(world, new MobEnemy(170, 635, 0, 0, 30), false);
        for (int i = 0; i < 20; i++) world.step(Map.of(), Map.of(), Set.of(A));
        assertEquals(0, world.playerView(A).getScore());
        for (int i = 0; i < 10; i++) world.step(Map.of(), Map.of(), Set.of());
        assertEquals(10, world.playerView(A).getScore());
        assertEquals(0, world.playerView(B).getScore());
    }

    @Test void offlinePlanesStillTakeRealEnemyDamageAndCanNaturallyLose() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        shots(world, new EliteEnemy(170, 674, 0, 10, 30).shoot());
        world.step(Map.of(), Map.of(), Set.of(B));
        assertEquals(990, world.playerView(A).getAircraft().getHp());
        assertFalse(world.playerView(A).isInvincible());
        place(world, new MobEnemy(170, 685, 0, 0, 30), false);
        place(world, new MobEnemy(341, 685, 0, 0, 30), false);
        world.step(Map.of(), Map.of(), Set.of());
        assertEquals(SharedWorldView.EndReason.ALL_PLAYERS_DOWN, world.snapshot().getEndReason());
    }

    @Test void reconnectDoesNotResetExistingDashCooldownOrShootCounter() {
        SharedWorld world = world(Difficulty.MEDIUM);
        world.step(Map.of(), Map.of(A, UP));
        for (int i = 0; i < 12; i++) world.step(Map.of(), Map.of(), Set.of(B));
        int cooldown = world.playerView(A).getCooldownTicks();
        assertTrue(cooldown > 0);
        world.step(Map.of(), Map.of(A, RIGHT), Set.of(A, B));
        assertEquals(0, world.playerView(A).getDashTicks());
        assertEquals(cooldown - 1, world.playerView(A).getCooldownTicks());
        assertFalse(world.playerView(A).isInvincible());
        for (int i = 0; i < 18; i++) world.step(Map.of(), Map.of(), Set.of(A, B));
        assertTrue(playerShots(world).stream().anyMatch(b -> A.equals(b.getOwnerPlayerId())));
    }

    @Test void independentAutomaticShotsHaveRealPowerOwnershipAndMovement() {
        SharedWorld world = world(Difficulty.MEDIUM);
        steps(world, 19);
        world.step(Map.of(A, RIGHT, B, UP), Map.of());
        assertEquals(179.6, world.playerView(A).getX(), 1e-9);
        assertEquals(675.4, world.playerView(B).getY(), 1e-9);
        List<SharedEntityView> shots = playerShots(world);
        assertEquals(List.of(A, B), List.of(shots.get(0).getOwnerPlayerId(), shots.get(1).getOwnerPlayerId()));
        assertEquals(30, shots.get(0).getEntity().getPower());
        long id = shots.get(0).getEntityId();
        int y = shots.get(0).getEntity().getLocationY();
        step(world);
        assertEquals(id, playerShots(world).get(0).getEntityId());
        assertEquals(y - 5, playerShots(world).get(0).getEntity().getLocationY());
    }

    @Test void mediumHeroesKeepIndependentShotCountsAcrossTick750() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        // 用场外静止敌机占满普通生成名额。两席暂不射击，让默认的 Boss 在第 500 步出场。
        int capacity = new SharedBattleRules(Difficulty.MEDIUM).enemies().getMaxAlive();
        for (int i = 0; i < capacity; i++) {
            place(world, new MobEnemy(50, -1000, 0, 0, 30), false);
        }
        for (int tick = 1; tick <= 500; tick++) world.step(Map.of(), Map.of(), Set.of());
        assertNotNull(world.snapshot().getBoss());
        for (int tick = 501; tick <= 720; tick++) world.step(Map.of(), Map.of(), Set.of());

        // A 从 721 起计数，B 从 731 起计数。两席都用真实 step、直射和在途子弹。
        List<Long> roundsA = new ArrayList<>();
        List<Long> roundsB = new ArrayList<>();
        for (int tick = 721; tick <= 761; tick++) {
            world.step(Map.of(), Map.of(), tick <= 730 ? Set.of(A) : Set.of(A, B));
            SharedWorldView frame = world.snapshot();
            assertEquals(tick, frame.getTick());
            for (SharedEntityView bullet : frame.getBullets()) {
                // 685 - 2 - 5 是本步生成并移动后的纵坐标。旧玩家弹已越过此位置。
                if (bullet.getEntity().getLocationY() != 678) continue;
                if (A.equals(bullet.getOwnerPlayerId())) roundsA.add(frame.getTick());
                if (B.equals(bullet.getOwnerPlayerId())) roundsB.add(frame.getTick());
            }
        }
        assertNull(world.snapshot().getEndReason());
        assertEquals(List.of(740L, 761L), roundsA);
        assertEquals(List.of(751L), roundsB);
    }

    @Test void bothPlayersHitSameEnemyAndLastEffectiveHitGetsOnlyReward() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        MobEnemy enemy = new MobEnemy(256, 635, 0, 0, 60);
        place(world, enemy, false);
        steps(world, 27);
        assertEquals(0, enemy.getHp());
        assertEquals(0, world.playerView(A).getScore());
        assertEquals(10, world.playerView(B).getScore()); // A first 30, B final 30, same step.
        steps(world, 5);
        assertEquals(10, totalScore(world));
    }

    @Test void simultaneousLastHitCanOnlyKillEnemyOnce() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        place(world, new MobEnemy(256, 635, 0, 0, 1), false);
        steps(world, 27);
        assertEquals(10, world.playerView(A).getScore());
        assertEquals(0, world.playerView(B).getScore());
    }

    @Test void bothPlayersDamageOneBossUsingRealHeroBulletsAndWinExactlyOnce() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        for (int i = 0; i < 45; i++) { world.movePlayer(A, UP); world.movePlayer(B, UP); }
        place(world, new BossEnemyFactory(180, new Random(1)).createAircraft(256, 100), true);
        for (int i = 0; i < 200 && world.snapshot().getEndReason() == null; i++) step(world);
        SharedWorldView ended = world.snapshot();
        assertEquals(SharedWorldView.EndReason.BOSS_DEFEATED, ended.getEndReason());
        assertEquals(0, ended.getBoss().getEntity().getHp());
        assertTrue(totalScore(world) >= 100);
        int score = totalScore(world);
        steps(world, 20);
        world.movePlayer(A, RIGHT);
        world.applyDamage(A, 1000);
        assertEquals(ended.getTick(), world.snapshot().getTick());
        assertEquals(score, totalScore(world));
        assertEquals(ended.getPlayers().get(0).getAircraft(), world.playerView(A).getAircraft());
    }

    @Test void simultaneousAttacksOnFinalBossHpCreditOnlyFirstPlayer() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        for (int i = 0; i < 45; i++) { world.movePlayer(A, UP); world.movePlayer(B, UP); }
        place(world, new BossEnemyFactory(1, new Random(1)).createAircraft(256, 100), true);
        for (int i = 0; i < 100 && world.snapshot().getEndReason() == null; i++) step(world);
        assertEquals(100, world.playerView(A).getScore());
        assertEquals(0, world.playerView(B).getScore());
        assertEquals(100, totalScore(world));
    }

    @Test void bossDeathWinsWhenBothPilotsDieInTheSameStep() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        place(world, new BossEnemyFactory(1, new Random(1)).createAircraft(256, 100), true);
        shots(world, List.of(new Bullet(EntityKind.HERO_BULLET, 256, 100, 0, 0, 30)), A);
        for (UUID id : List.of(A, B)) {
            world.applyDamage(id, world.playerView(id).getAircraft().getHp() - 1);
            injectShotAtPlayer(world, id);
        }
        step(world);
        assertEquals(0, world.playerView(A).getAircraft().getHp());
        assertEquals(0, world.playerView(B).getAircraft().getHp());
        assertEquals(SharedWorldView.EndReason.BOSS_DEFEATED, world.snapshot().getEndReason());
        assertEquals(100, totalScore(world));
    }

    @Test void enemyAndBossShotsDamageIndependentPlayers() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        // Collision fixture uses the real shooting strategies, with no direct HP mutation.
        shots(world, new EliteEnemy(170, 674, 0, 10, 30).shoot());
        step(world);
        assertEquals(990, world.playerView(A).getAircraft().getHp());
        assertEquals(1000, world.playerView(B).getAircraft().getHp());
        shots(world, new BossEnemyFactory(new Random(1)).createAircraft(341, 675).shoot());
        step(world);
        assertTrue(world.playerView(B).getAircraft().getHp() < 1000);
    }

    @Test void oneEnemyBulletOnlyHitsFirstOverlappingPlayer() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        shots(world, new EliteEnemy(256, 674, 0, 10, 30).shoot());
        step(world);
        assertEquals(990, world.playerView(A).getAircraft().getHp());
        assertEquals(1000, world.playerView(B).getAircraft().getHp());
    }

    @Test void deadPlayerCannotMoveDashOrShootAndTeammateContinues() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        place(world, new MobEnemy(170, 685, 0, 0, 30), false);
        step(world);
        assertFalse(world.playerView(A).getAircraft().isValid());
        assertNull(world.snapshot().getEndReason());
        world.step(Map.of(A, RIGHT, B, RIGHT), Map.of(A, UP));
        assertEquals(170, world.playerView(A).getX());
        assertEquals(0, world.playerView(A).getDashTicks());
        assertEquals(350.6, world.playerView(B).getX(), 1e-9);
        steps(world, 18);
        assertEquals(List.of(B), playerShots(world).stream().map(SharedEntityView::getOwnerPlayerId).collect(java.util.stream.Collectors.toList()));
    }

    @Test void realAircraftCollisionsKillBothAndFreezeDefeat() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        place(world, new MobEnemy(170, 685, 0, 0, 30), false);
        place(world, new MobEnemy(341, 685, 0, 0, 30), false);
        step(world);
        assertEquals(SharedWorldView.EndReason.ALL_PLAYERS_DOWN, world.snapshot().getEndReason());
        steps(world, 10);
        assertEquals(1, world.snapshot().getTick());
        assertEquals(0, totalScore(world));
    }

    @Test void dashKeepsFractionalPositionHasSixStepsAndNeverRestoresOldCenter() {
        SharedWorld world = world(Difficulty.EASY);
        world.movePlayer(A, JoystickDirection.fromAxes(0.6, -0.8));
        double x = world.playerView(A).getX(), y = world.playerView(A).getY();
        world.step(Map.of(A, UP), Map.of(A, RIGHT));
        assertEquals(x + 25, world.playerView(A).getX(), 1e-9);
        assertEquals(y, world.playerView(A).getY());
        for (int i = 0; i < 5; i++) world.step(Map.of(), Map.of(A, UP)); // Repeats cannot redirect or extend.
        assertEquals(x + 150, world.playerView(A).getX(), 1e-9);
        assertEquals(0, world.playerView(A).getDashTicks());
        assertEquals(6, world.playerView(A).getInvincibleTicks());
        steps(world, 6);
        assertEquals(x + 150, world.playerView(A).getX(), 1e-9);
        assertEquals(125, world.playerView(A).getCooldownTicks());
        world.step(Map.of(), Map.of(A, UP));
        assertEquals(124, world.playerView(A).getCooldownTicks());
        assertEquals(y - 7 * 9.6, world.playerView(A).getY(), 1e-9);
        assertEquals(0, world.playerView(B).getCooldownTicks());
    }

    @Test void dashCooldownHasAnExactBoundaryAndIsIndependentForEachPlayer() {
        SharedWorld world = SharedWorld.create("cooldown", List.of(A, B), Difficulty.EASY, 3);
        world.step(Map.of(), Map.of(A, RIGHT));
        steps(world, 11);
        assertEquals(125, world.playerView(A).getCooldownTicks());
        steps(world, 124);
        assertTrue(world.playerView(A).getAircraft().isValid());
        assertEquals(1, world.playerView(A).getCooldownTicks());
        double x = world.playerView(A).getX();
        world.step(Map.of(), Map.of(A, RIGHT, B, UP));
        assertEquals(0, world.playerView(A).getDashTicks());
        assertEquals(0, world.playerView(A).getCooldownTicks());
        assertEquals(5, world.playerView(B).getDashTicks());
        world.step(Map.of(), Map.of(A, RIGHT));
        assertEquals(5, world.playerView(A).getDashTicks());
        assertEquals(x + 25, world.playerView(A).getX(), 1e-9);
    }

    @Test void dashImmunityRejectsRealBulletDamageAndExpiresAtExactStep() throws Exception {
        SharedWorld world = world(Difficulty.EASY);
        world.step(Map.of(), Map.of(A, JoystickDirection.fromAxes(0, 0)));
        injectShotAtPlayer(world, A);
        step(world);
        assertEquals(1200, world.playerView(A).getAircraft().getHp());
        steps(world, 9); // tick 11: one invincible tick remains.
        assertEquals(1, world.playerView(A).getInvincibleTicks());
        injectShotAtPlayer(world, A);
        step(world);
        assertEquals(1190, world.playerView(A).getAircraft().getHp());
    }

    @Test void lastDashStepAndOneMoreStepCanRamBeforeOnlyImmunityRemains() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        world.step(Map.of(), Map.of(A, UP));
        steps(world, 4);
        // 第 6 步到达 y=535。前两架小怪被撞毁，第 8 步玩家免伤且第三架小怪仍在。
        for (int tick = 6; tick <= 8; tick++) {
            place(world, new MobEnemy(170, 535, 0, 0, 30), false);
            step(world);
            assertEquals(12 - tick, world.playerView(A).getInvincibleTicks());
            assertEquals(tick == 6 ? 10 : 20, world.playerView(A).getScore());
            assertTrue(world.playerView(A).getAircraft().isValid());
        }
        assertEquals(1, world.snapshot().getEnemies().size());
    }

    @Test void dashCanKillOrdinaryEnemyButBossBodyRemainsLethal() throws Exception {
        SharedWorld world = world(Difficulty.MEDIUM);
        place(world, new MobEnemy(195, 685, 0, 0, 30), false);
        world.step(Map.of(), Map.of(A, RIGHT));
        assertEquals(10, world.playerView(A).getScore());
        assertTrue(world.playerView(A).getAircraft().isValid());
        place(world, new BossEnemyFactory(new Random(1)).createAircraft(220, 685), true);
        step(world);
        assertFalse(world.playerView(A).getAircraft().isValid());
        assertTrue(world.snapshot().getBoss().getEntity().isValid());
        assertTrue(world.snapshot().getBoss().getEntity().getHp() > 0);
    }

    @Test void dashClampsFullRectangleAndKeepsDiagonalSpeed() {
        SharedWorld world = world(Difficulty.EASY);
        world.step(Map.of(), Map.of(A, JoystickDirection.fromAxes(1, -1)));
        assertEquals(25, Math.hypot(world.playerView(A).getX() - 170, world.playerView(A).getY() - 685), 1e-9);
        SharedWorld edge = world(Difficulty.EASY);
        for (int i = 0; i < 100; i++) edge.movePlayer(A, RIGHT);
        edge.step(Map.of(), Map.of(A, RIGHT));
        assertEquals(462, edge.playerView(A).getX());
        for (int i = 0; i < 100; i++) edge.movePlayer(B, UP);
        edge.step(Map.of(), Map.of(B, UP));
        assertEquals(41.5, edge.playerView(B).getY());
    }

    @ParameterizedTest @EnumSource(Difficulty.class)
    void actualDifficultyControlsHpSpawnAndBoss(Difficulty difficulty) {
        // 两人向两侧移动。这组种子使玩家能撑到正式时限，且不会靠得分提前引出 Boss。
        long seed = difficulty == Difficulty.HARD ? 42 : 41;
        SharedWorld world = SharedWorld.create("m", List.of(A, B), difficulty, seed);
        SharedBattleRules rules = new SharedBattleRules(difficulty);
        assertEquals(rules.heroHp(), world.playerView(A).getAircraft().getMaxHp());
        world.step(Map.of(A, JoystickDirection.fromAxes(-1, 0), B, RIGHT), Map.of());
        steps(world, 39);
        assertFalse(world.snapshot().getEnemies().isEmpty());
        int deadline = difficulty == Difficulty.EASY ? 1500 : 500;
        steps(world, deadline - 1 - (int) world.snapshot().getTick());
        assertNull(world.snapshot().getBoss());
        assertNull(world.snapshot().getEndReason());
        step(world);
        assertEquals(deadline, world.snapshot().getTick());
        if (rules.hasBoss()) {
            assertEquals(rules.bossHp(), world.snapshot().getBoss().getEntity().getMaxHp());
        } else {
            assertNull(world.snapshot().getBoss());
            assertEquals(SharedWorldView.EndReason.TIME_LIMIT, world.snapshot().getEndReason());
        }
    }

    @Test void hardReusesHigherHpFasterSpawnAndLegacyProgression() {
        SharedBattleRules medium = new SharedBattleRules(Difficulty.MEDIUM), hard = new SharedBattleRules(Difficulty.HARD);
        assertTrue(hard.bossHp() > medium.bossHp());
        assertTrue(hard.enemies().getMobHp() > medium.enemies().getMobHp());
        assertTrue(hard.spawnCycle(1) < medium.spawnCycle(1));
        assertEquals(15, hard.heroShootCycle(750));
        assertEquals(13, hard.enemyShootCycle(750));
        assertEquals(1.15, hard.enemyHpMultiplier(750), 1e-9);
    }

    @Test void identicalSeedReplayIsIndependentOfOtherRoomsAndSnapshotsStayImmutable() {
        SharedWorld a = world(Difficulty.HARD), b = world(Difficulty.HARD), unrelated = world(Difficulty.MEDIUM);
        steps(a, 30);
        SharedWorldView old = a.snapshot();
        String frozen = fingerprint(old);
        for (int i = 0; i < 30; i++) { steps(unrelated, 2); step(b); }
        assertEquals(frozen, fingerprint(b.snapshot()));
        steps(a, 20);
        assertEquals(frozen, fingerprint(old));
        assertThrows(UnsupportedOperationException.class, () -> old.getEnemies().clear());
        assertThrows(UnsupportedOperationException.class, () -> old.getBullets().clear());
    }

    @Test void entitiesRemainBoundedIdsNeverReappearAndDeadEntitiesAreCleaned() {
        SharedWorld world = world(Difficulty.EASY);
        Set<Long> disappeared = new HashSet<>(), previous = new HashSet<>();
        for (int i = 0; i < 1500 && world.snapshot().getEndReason() == null; i++) {
            step(world);
            SharedWorldView view = world.snapshot();
            Set<Long> ids = new HashSet<>();
            for (SharedEntityView entity : view.getEnemies()) assertTrue(ids.add(entity.getEntityId()));
            for (SharedEntityView entity : view.getBullets()) assertTrue(ids.add(entity.getEntityId()));
            assertTrue(Collections.disjoint(ids, disappeared));
            previous.removeAll(ids); disappeared.addAll(previous); previous = ids;
            assertTrue(view.getEnemies().size() <= 4);
            assertTrue(view.getBullets().size() <= SharedWorld.MAX_BULLETS);
        }
        assertFalse(disappeared.isEmpty());
    }

    @Test void productionTimingReallySpawnsAndDefeatsBossWithOnlyMovesAndAutomaticShooting() {
        for (Difficulty difficulty : List.of(Difficulty.MEDIUM, Difficulty.HARD)) {
            SharedWorld world = SharedWorld.create("production", List.of(A, B), difficulty,
                    difficulty == Difficulty.MEDIUM ? 2 : 14);
            for (int i = 0; i < 2500 && world.snapshot().getEndReason() == null; i++) {
                Map<UUID, JoystickDirection> dashes = new HashMap<>();
                for (UUID id : List.of(A, B)) {
                    PlayerAircraftView player = world.playerView(id);
                    for (SharedEntityView enemy : world.snapshot().getEnemies()) {
                        if (Math.abs(enemy.getEntity().getLocationX() - player.getX()) < 115
                                && enemy.getEntity().getLocationY() > player.getY() - 150) {
                            dashes.put(id, JoystickDirection.fromAxes(player.getX() < 256 ? 1 : -1, 0));
                            break;
                        }
                    }
                }
                world.step(Map.of(), dashes);
            }
            assertEquals(SharedWorldView.EndReason.BOSS_DEFEATED, world.snapshot().getEndReason(), difficulty.name());
            assertEquals(0, world.snapshot().getBoss().getEntity().getHp());
        }
    }

    private void alignPlayers(SharedWorld world) {
        for (int i = 0; i < 9; i++) { world.movePlayer(A, RIGHT); world.movePlayer(B, JoystickDirection.fromAxes(-1, 0)); }
    }
    private int totalScore(SharedWorld world) { return world.playerView(A).getScore() + world.playerView(B).getScore(); }
    private List<SharedEntityView> playerShots(SharedWorld world) {
        List<SharedEntityView> result = new ArrayList<>();
        for (SharedEntityView shot : world.snapshot().getBullets()) if (shot.getOwnerPlayerId() != null) result.add(shot);
        return result;
    }
    private String fingerprint(SharedWorldView view) {
        StringBuilder value = new StringBuilder().append(view.getTick());
        for (SharedEntityView entity : view.getEnemies()) value.append(entity.getEntityId()).append(':').append(entity.getEntity().hashCode());
        for (SharedEntityView entity : view.getBullets()) value.append(entity.getEntityId()).append(':').append(entity.getEntity().hashCode());
        for (PlayerAircraftView player : view.getPlayers()) value.append(player.getAircraft().hashCode()).append(':').append(player.getScore());
        return value.toString();
    }
    // Only targeted collision fixtures inspect private containers. End-to-end tests use production spawning exclusively.
    @SuppressWarnings("unchecked")
    private void place(SharedWorld world, AbstractAircraft enemy, boolean boss) throws Exception {
        Method track = SharedWorld.class.getDeclaredMethod("track", FlyingObject.class, UUID.class);
        track.setAccessible(true);
        Object tracked = track.invoke(world, enemy, null);
        Field field = SharedWorld.class.getDeclaredField(boss ? "boss" : "enemies"); field.setAccessible(true);
        if (boss) field.set(world, tracked); else ((List<Object>) field.get(world)).add(tracked);
    }
    private void shots(SharedWorld world, List<Bullet> shots) throws Exception {
        shots(world, shots, null);
    }
    private void shots(SharedWorld world, List<Bullet> shots, UUID owner) throws Exception {
        Method add = SharedWorld.class.getDeclaredMethod("addBullets", List.class, UUID.class); add.setAccessible(true);
        add.invoke(world, shots, owner);
    }
    private void injectShotAtPlayer(SharedWorld world, UUID id) throws Exception {
        PlayerAircraftView player = world.playerView(id);
        shots(world, new EliteEnemy((int) player.getX(), (int) player.getY() - 11, 0, 10, 30).shoot());
    }
}
