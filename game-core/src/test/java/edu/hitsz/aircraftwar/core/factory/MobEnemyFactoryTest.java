package edu.hitsz.aircraftwar.core.factory;

import edu.hitsz.aircraftwar.core.entity.AbstractAircraft;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.MobEnemy;
import edu.hitsz.aircraftwar.core.world.CoreWorld;
import edu.hitsz.aircraftwar.core.world.WorldView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobEnemyFactoryTest {
    @Test
    void defaultFactoryCreatesAnIndependentMobAtTheGivenCenter() {
        AircraftFactory factory = new MobEnemyFactory();
        AbstractAircraft enemy = factory.createAircraft(40, 15);

        assertTrue(enemy instanceof MobEnemy);
        assertEquals(EntityKind.MOB_ENEMY, enemy.getKind());
        assertEquals(40, enemy.getLocationX());
        assertEquals(15, enemy.getLocationY());
        assertEquals(30, enemy.getHp());
        assertEquals(30, enemy.getMaxHp());
        assertFalse(enemy.notValid());
        enemy.forward();
        assertEquals(40, enemy.getLocationX());
        assertEquals(25, enemy.getLocationY());
    }

    @Test
    void explicitHitPointsAndSeparateInstancesStayIndependent() {
        MobEnemyFactory factory = new MobEnemyFactory(55);
        AbstractAircraft first = factory.createAircraft(10, 20);
        AbstractAircraft second = factory.createAircraft(10, 20);

        assertNotSame(first, second);
        assertEquals(55, first.getHp());
        assertEquals(55, second.getHp());
        first.setLocation(11, 21);
        first.decreaseHp(5);
        first.forward();

        assertEquals(11, first.getLocationX());
        assertEquals(31, first.getLocationY());
        assertEquals(50, first.getHp());
        assertEquals(10, second.getLocationX());
        assertEquals(20, second.getLocationY());
        assertEquals(55, second.getHp());
        assertFalse(second.notValid());
        assertEquals(30, new MobEnemyFactory().createAircraft(1, 2).getHp());
    }

    @Test
    void nonPositiveHitPointsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new MobEnemyFactory(0));
        assertThrows(IllegalArgumentException.class, () -> new MobEnemyFactory(-3));
    }

    @Test
    void factoryMobJoinsTheWorldWithoutReplacingDirectSpawns() {
        CoreWorld world = new CoreWorld();
        world.addMobEnemy(70, 80, 3, 4, 20);
        world.addMobEnemyFromFactory(120, 30, 45);

        WorldView before = world.view();
        assertEquals(2, before.getMobEnemies().size());
        assertEquals(70, before.getMobEnemies().get(0).getLocationX());
        assertEquals(80, before.getMobEnemies().get(0).getLocationY());
        assertEquals(20, before.getMobEnemies().get(0).getHp());
        assertEquals(120, before.getMobEnemies().get(1).getLocationX());
        assertEquals(30, before.getMobEnemies().get(1).getLocationY());
        assertEquals(45, before.getMobEnemies().get(1).getHp());
        assertEquals(45, before.getMobEnemies().get(1).getMaxHp());

        WorldView after = world.step();
        assertEquals(73, after.getMobEnemies().get(0).getLocationX());
        assertEquals(84, after.getMobEnemies().get(0).getLocationY());
        assertEquals(120, after.getMobEnemies().get(1).getLocationX());
        assertEquals(40, after.getMobEnemies().get(1).getLocationY());
        assertEquals(45, after.getMobEnemies().get(1).getHp());
    }

    @Test
    void rejectedFactoryHitPointsDoNotEnterTheWorld() {
        CoreWorld world = new CoreWorld();
        world.addMobEnemyFromFactory(12, 18, 30);

        assertThrows(IllegalArgumentException.class, () -> world.addMobEnemyFromFactory(1, 2, 0));
        assertThrows(IllegalArgumentException.class, () -> world.addMobEnemyFromFactory(1, 2, -8));

        WorldView view = world.view();
        assertEquals(1, view.getMobEnemies().size());
        assertEquals(12, view.getMobEnemies().get(0).getLocationX());
        assertEquals(18, view.getMobEnemies().get(0).getLocationY());
        assertEquals(30, view.getMobEnemies().get(0).getHp());
    }

    @Test
    void twoWorldsDoNotShareFactoryMobs() {
        CoreWorld first = new CoreWorld();
        CoreWorld second = new CoreWorld();
        first.addMobEnemyFromFactory(10, 20, 30);
        second.addMobEnemyFromFactory(15, 25, 50);

        WorldView moved = first.step();
        WorldView untouched = second.view();

        assertEquals(30, moved.getMobEnemies().get(0).getLocationY());
        assertEquals(30, moved.getMobEnemies().get(0).getHp());
        assertEquals(15, untouched.getMobEnemies().get(0).getLocationX());
        assertEquals(25, untouched.getMobEnemies().get(0).getLocationY());
        assertEquals(50, untouched.getMobEnemies().get(0).getHp());
    }
}
