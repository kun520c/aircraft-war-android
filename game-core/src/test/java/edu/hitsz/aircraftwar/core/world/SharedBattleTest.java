package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.Difficulty;
import edu.hitsz.aircraftwar.core.difficulty.SharedBattleRules;
import edu.hitsz.aircraftwar.core.entity.*;
import edu.hitsz.aircraftwar.core.factory.BossEnemyFactory;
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
    private void steps(SharedWorld world, int count) {
        for (int i = 0; i < count; i++) world.step();
    }

    /** 模拟玩家推杆、按下冲刺、立即松开摇杆。 */
    private void dashAndCenter(SharedWorld world, UUID id, JoystickDirection direction) {
        world.setDirection(id, direction);
        world.dash(id);
        world.setDirection(id, JoystickDirection.fromAxes(0, 0));
    }

    @Test void deadPilotStopsFiringWhileHisLastBulletKeepsMovingAndEarnsTheKill() {
        SharedWorld world = world(Difficulty.MEDIUM);
        world.addEnemy(new MobEnemy(170, 635, 0, 0, 30));
        steps(world, 20);
        SharedEntityView shot = playerShots(world).get(0);
        assertEquals(A, shot.getOwnerPlayerId());
        assertEquals(0, world.playerView(A).getScore());
        world.applyDamage(A, 1000);
        world.step();
        assertEquals(shot.getEntityId(), playerShots(world).get(0).getEntityId());
        assertEquals(shot.getEntity().getLocationY() - 5, playerShots(world).get(0).getEntity().getLocationY());
        steps(world, 19);
        assertEquals(10, world.playerView(A).getScore());
        assertEquals(0, world.playerView(B).getScore());
        assertEquals(2, playerShots(world).size());
        for (SharedEntityView bullet : playerShots(world)) assertEquals(B, bullet.getOwnerPlayerId());
    }

    @Test void damagedPlanesCanStillLoseTogether() {
        SharedWorld world = world(Difficulty.MEDIUM);
        world.addBullets(new EliteEnemy(170, 674, 0, 10, 30).shoot(), null);
        world.step();
        assertEquals(990, world.playerView(A).getAircraft().getHp());
        assertFalse(world.playerView(A).isInvincible());
        world.addEnemy(new MobEnemy(170, 685, 0, 0, 30));
        world.addEnemy(new MobEnemy(341, 685, 0, 0, 30));
        world.step();
        assertEquals(SharedWorldView.EndReason.ALL_PLAYERS_DOWN, world.snapshot().getEndReason());
    }

    @Test void independentAutomaticShotsHaveRealPowerOwnershipAndMovement() {
        SharedWorld world = world(Difficulty.MEDIUM);
        steps(world, 19);
        world.setDirection(A, RIGHT);
        world.setDirection(B, UP);
        world.step();
        assertEquals(179.6, world.playerView(A).getX(), 1e-9);
        assertEquals(675.4, world.playerView(B).getY(), 1e-9);
        List<SharedEntityView> shots = playerShots(world);
        assertEquals(List.of(A, B), List.of(shots.get(0).getOwnerPlayerId(), shots.get(1).getOwnerPlayerId()));
        assertEquals(30, shots.get(0).getEntity().getPower());
        long id = shots.get(0).getEntityId();
        int y = shots.get(0).getEntity().getLocationY();
        world.step();
        assertEquals(id, playerShots(world).get(0).getEntityId());
        assertEquals(y - 5, playerShots(world).get(0).getEntity().getLocationY());
    }

    @Test void bothHeroesKeepTheAccumulatedShotCycleAcrossTick750() {
        SharedWorld world = world(Difficulty.MEDIUM);
        // 场外敌机占满生成名额。Boss 放在战场下方，确保能跨过难度切换的第 750 步。
        int capacity = new SharedBattleRules(Difficulty.MEDIUM).enemies().getMaxAlive();
        for (int i = 0; i < capacity; i++) {
            world.addEnemy(new MobEnemy(50, -1000, 0, 0, 30));
        }
        world.addEnemy(new BossEnemyFactory(new Random(1)).createAircraft(256, 1500));
        steps(world, 720);
        List<Long> roundsA = new ArrayList<>();
        List<Long> roundsB = new ArrayList<>();
        for (int tick = 721; tick <= 761; tick++) {
            world.step();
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
        assertEquals(List.of(740L, 761L), roundsB);
    }

    @Test void bothPlayersHitSameEnemyAndLastEffectiveHitGetsOnlyReward() {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        MobEnemy enemy = new MobEnemy(256, 635, 0, 0, 60);
        world.addEnemy(enemy);
        steps(world, 27);
        assertEquals(0, enemy.getHp());
        assertEquals(0, world.playerView(A).getScore());
        assertEquals(10, world.playerView(B).getScore()); // A first 30, B final 30, same step.
        steps(world, 5);
        assertEquals(10, totalScore(world));
    }

    @Test void simultaneousLastHitCanOnlyKillEnemyOnce() {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        world.addEnemy(new MobEnemy(256, 635, 0, 0, 1));
        steps(world, 27);
        assertEquals(10, world.playerView(A).getScore());
        assertEquals(0, world.playerView(B).getScore());
    }

    @Test void bothPlayersDamageOneBossUsingRealHeroBulletsAndWinExactlyOnce() {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        for (int i = 0; i < 45; i++) { world.movePlayer(A, UP); world.movePlayer(B, UP); }
        world.addEnemy(new BossEnemyFactory(180, new Random(1)).createAircraft(256, 100));
        for (int i = 0; i < 200 && world.snapshot().getEndReason() == null; i++) world.step();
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

    @Test void simultaneousAttacksOnFinalBossHpCreditOnlyFirstPlayer() {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        for (int i = 0; i < 45; i++) { world.movePlayer(A, UP); world.movePlayer(B, UP); }
        world.addEnemy(new BossEnemyFactory(1, new Random(1)).createAircraft(256, 100));
        for (int i = 0; i < 100 && world.snapshot().getEndReason() == null; i++) world.step();
        assertEquals(100, world.playerView(A).getScore());
        assertEquals(0, world.playerView(B).getScore());
        assertEquals(100, totalScore(world));
    }

    @Test void bossDeathWinsWhenBothPilotsDieInTheSameStep() {
        SharedWorld world = world(Difficulty.MEDIUM);
        world.addEnemy(new BossEnemyFactory(1, new Random(1)).createAircraft(256, 100));
        world.addBullets(List.of(new Bullet(EntityKind.HERO_BULLET, 256, 100, 0, 0, 30)), A);
        for (UUID id : List.of(A, B)) {
            world.applyDamage(id, world.playerView(id).getAircraft().getHp() - 1);
            injectShotAtPlayer(world, id);
        }
        world.step();
        assertEquals(0, world.playerView(A).getAircraft().getHp());
        assertEquals(0, world.playerView(B).getAircraft().getHp());
        assertEquals(SharedWorldView.EndReason.BOSS_DEFEATED, world.snapshot().getEndReason());
        assertEquals(100, totalScore(world));
    }

    @Test void enemyAndBossShotsDamageIndependentPlayers() {
        SharedWorld world = world(Difficulty.MEDIUM);
        // Collision fixture uses the real shooting strategies, with no direct HP mutation.
        world.addBullets(new EliteEnemy(170, 674, 0, 10, 30).shoot(), null);
        world.step();
        assertEquals(990, world.playerView(A).getAircraft().getHp());
        assertEquals(1000, world.playerView(B).getAircraft().getHp());
        world.addBullets(new BossEnemyFactory(new Random(1)).createAircraft(341, 675).shoot(), null);
        world.step();
        assertTrue(world.playerView(B).getAircraft().getHp() < 1000);
    }

    @Test void oneEnemyBulletOnlyHitsFirstOverlappingPlayer() {
        SharedWorld world = world(Difficulty.MEDIUM);
        alignPlayers(world);
        world.addBullets(new EliteEnemy(256, 674, 0, 10, 30).shoot(), null);
        world.step();
        assertEquals(990, world.playerView(A).getAircraft().getHp());
        assertEquals(1000, world.playerView(B).getAircraft().getHp());
    }

    @Test void deadPlayerCannotMoveDashOrShootAndTeammateContinues() {
        SharedWorld world = world(Difficulty.MEDIUM);
        world.addEnemy(new MobEnemy(170, 685, 0, 0, 30));
        world.step();
        assertFalse(world.playerView(A).getAircraft().isValid());
        assertNull(world.snapshot().getEndReason());
        world.setDirection(A, UP);
        world.dash(A);
        world.setDirection(A, RIGHT);
        world.setDirection(B, RIGHT);
        world.step();
        assertEquals(170, world.playerView(A).getX());
        assertEquals(0, world.playerView(A).getDashTicks());
        assertEquals(350.6, world.playerView(B).getX(), 1e-9);
        steps(world, 18);
        assertEquals(List.of(B), playerShots(world).stream().map(SharedEntityView::getOwnerPlayerId).collect(java.util.stream.Collectors.toList()));
    }

    @Test void realAircraftCollisionsKillBothAndFreezeDefeat() {
        SharedWorld world = world(Difficulty.MEDIUM);
        world.addEnemy(new MobEnemy(170, 685, 0, 0, 30));
        world.addEnemy(new MobEnemy(341, 685, 0, 0, 30));
        world.step();
        assertEquals(SharedWorldView.EndReason.ALL_PLAYERS_DOWN, world.snapshot().getEndReason());
        steps(world, 10);
        assertEquals(1, world.snapshot().getTick());
        assertEquals(0, totalScore(world));
    }

    @Test void dashKeepsFractionalPositionHasSixStepsAndRestoresPreDashCenter() {
        SharedWorld world = world(Difficulty.EASY);
        world.movePlayer(A, JoystickDirection.fromAxes(0.6, -0.8));
        double x = world.playerView(A).getX(), y = world.playerView(A).getY();
        world.setDirection(A, RIGHT);
        world.dash(A);
        world.setDirection(A, UP);
        world.step();
        assertEquals(x + 25, world.playerView(A).getX(), 1e-9);
        assertEquals(y, world.playerView(A).getY());
        for (int i = 0; i < 5; i++) {
            world.dash(A); // 重复按键不能改变方向或延长冲刺。
            world.step();
        }
        assertEquals(x + 150, world.playerView(A).getX(), 1e-9);
        assertEquals(0, world.playerView(A).getDashTicks());
        assertEquals(6, world.playerView(A).getInvincibleTicks());
        world.step(); // 无敌 6 → 5：还在冲刺终点，普通移动朝 UP
        assertEquals(x + 150, world.playerView(A).getX(), 1e-9);
        assertEquals(5, world.playerView(A).getInvincibleTicks());
        world.step(); // 无敌 5 → 4：和单机一样弹回冲刺前的位置（小数中心也还原）
        assertEquals(4, world.playerView(A).getInvincibleTicks());
        assertEquals(x, world.playerView(A).getX(), 1e-9);
        assertEquals(y, world.playerView(A).getY(), 1e-9);
        steps(world, 4); // 无敌 4 → 0，从原位继续朝 UP 普通移动 4 步后开始冷却
        assertEquals(x, world.playerView(A).getX(), 1e-9);
        assertEquals(y - 4 * 9.6, world.playerView(A).getY(), 1e-9);
        assertEquals(125, world.playerView(A).getCooldownTicks());
        world.dash(A); // 冷却期间的按键无效，普通移动仍然朝上。
        world.step();
        assertEquals(124, world.playerView(A).getCooldownTicks());
        assertEquals(y - 5 * 9.6, world.playerView(A).getY(), 1e-9);
        assertEquals(0, world.playerView(B).getCooldownTicks());
    }

    @Test void dashCooldownHasAnExactBoundaryAndIsIndependentForEachPlayer() {
        SharedWorld world = SharedWorld.create("cooldown", List.of(A, B), Difficulty.EASY, 3);
        dashAndCenter(world, A, RIGHT);
        world.step();
        steps(world, 11);
        assertEquals(125, world.playerView(A).getCooldownTicks());
        steps(world, 124);
        assertTrue(world.playerView(A).getAircraft().isValid());
        assertEquals(1, world.playerView(A).getCooldownTicks());
        double x = world.playerView(A).getX();
        dashAndCenter(world, A, RIGHT);
        dashAndCenter(world, B, UP);
        world.step();
        assertEquals(0, world.playerView(A).getDashTicks());
        assertEquals(0, world.playerView(A).getCooldownTicks());
        assertEquals(5, world.playerView(B).getDashTicks());
        dashAndCenter(world, A, RIGHT);
        world.step();
        assertEquals(5, world.playerView(A).getDashTicks());
        assertEquals(x + 25, world.playerView(A).getX(), 1e-9);
    }

    @Test void dashImmunityRejectsRealBulletDamageAndExpiresAtExactStep() {
        SharedWorld world = world(Difficulty.EASY);
        dashAndCenter(world, A, JoystickDirection.fromAxes(0, 0));
        world.step();
        injectShotAtPlayer(world, A);
        world.step();
        assertEquals(1200, world.playerView(A).getAircraft().getHp());
        steps(world, 9); // tick 11: one invincible tick remains.
        assertEquals(1, world.playerView(A).getInvincibleTicks());
        injectShotAtPlayer(world, A);
        world.step();
        assertEquals(1190, world.playerView(A).getAircraft().getHp());
    }

    @Test void lastDashStepAndOneMoreStepCanRamBeforeOnlyImmunityRemains() {
        SharedWorld world = world(Difficulty.MEDIUM);
        dashAndCenter(world, A, UP);
        world.step();
        steps(world, 4);
        // 第 6 步到达 y=535。前两架小怪被撞毁，第 8 步玩家免伤且第三架小怪仍在。
        for (int tick = 6; tick <= 8; tick++) {
            world.addEnemy(new MobEnemy(170, 535, 0, 0, 30));
            world.step();
            assertEquals(12 - tick, world.playerView(A).getInvincibleTicks());
            assertEquals(tick == 6 ? 10 : 20, world.playerView(A).getScore());
            assertTrue(world.playerView(A).getAircraft().isValid());
        }
        assertEquals(1, world.snapshot().getEnemies().size());
    }

    @Test void dashCanKillOrdinaryEnemyButBossBodyRemainsLethal() {
        SharedWorld world = world(Difficulty.MEDIUM);
        world.addEnemy(new MobEnemy(195, 685, 0, 0, 30));
        dashAndCenter(world, A, RIGHT);
        world.step();
        assertEquals(10, world.playerView(A).getScore());
        assertTrue(world.playerView(A).getAircraft().isValid());
        world.addEnemy(new BossEnemyFactory(new Random(1)).createAircraft(220, 685));
        world.step();
        assertFalse(world.playerView(A).getAircraft().isValid());
        assertTrue(world.snapshot().getBoss().getEntity().isValid());
        assertTrue(world.snapshot().getBoss().getEntity().getHp() > 0);
    }

    @Test void dashClampsFullRectangleAndKeepsDiagonalSpeed() {
        SharedWorld world = world(Difficulty.EASY);
        dashAndCenter(world, A, JoystickDirection.fromAxes(1, -1));
        world.step();
        assertEquals(25, Math.hypot(world.playerView(A).getX() - 170, world.playerView(A).getY() - 685), 1e-9);
        SharedWorld edge = world(Difficulty.EASY);
        for (int i = 0; i < 100; i++) edge.movePlayer(A, RIGHT);
        dashAndCenter(edge, A, RIGHT);
        edge.step();
        assertEquals(462, edge.playerView(A).getX());
        for (int i = 0; i < 100; i++) edge.movePlayer(B, UP);
        dashAndCenter(edge, B, UP);
        edge.step();
        assertEquals(41.5, edge.playerView(B).getY());
    }

    @ParameterizedTest @EnumSource(Difficulty.class)
    void actualDifficultyControlsHpSpawnAndBoss(Difficulty difficulty) {
        // 两人向两侧移动。这组种子使玩家能撑到正式时限，且不会靠得分提前引出 Boss。
        long seed = difficulty == Difficulty.HARD ? 42 : 41;
        SharedWorld world = SharedWorld.create("m", List.of(A, B), difficulty, seed);
        SharedBattleRules rules = new SharedBattleRules(difficulty);
        assertEquals(rules.heroHp(), world.playerView(A).getAircraft().getMaxHp());
        world.setDirection(A, JoystickDirection.fromAxes(-1, 0));
        world.setDirection(B, RIGHT);
        world.step();
        steps(world, 39);
        assertFalse(world.snapshot().getEnemies().isEmpty());
        int deadline = difficulty == Difficulty.EASY ? 1500 : 500;
        steps(world, deadline - 1 - (int) world.snapshot().getTick());
        assertNull(world.snapshot().getBoss());
        assertNull(world.snapshot().getEndReason());
        world.step();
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
        for (int i = 0; i < 30; i++) { steps(unrelated, 2); b.step(); }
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
            world.step();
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
                for (UUID id : List.of(A, B)) {
                    PlayerAircraftView player = world.playerView(id);
                    JoystickDirection dodge = JoystickDirection.fromAxes(0, 0);
                    for (SharedEntityView enemy : world.snapshot().getEnemies()) {
                        if (Math.abs(enemy.getEntity().getLocationX() - player.getX()) < 115
                                && enemy.getEntity().getLocationY() > player.getY() - 150) {
                            // 冲刺现在会弹回原位（同单机），躲避改为用摇杆朝远离威胁的方向横移。
                            dodge = JoystickDirection.fromAxes(
                                    player.getX() >= enemy.getEntity().getLocationX() ? 1 : -1, 0);
                            break;
                        }
                    }
                    world.setDirection(id, dodge);
                }
                world.step();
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
    private void injectShotAtPlayer(SharedWorld world, UUID id) {
        PlayerAircraftView player = world.playerView(id);
        world.addBullets(new EliteEnemy((int) player.getX(), (int) player.getY() - 11, 0, 10, 30).shoot(), null);
    }
}
