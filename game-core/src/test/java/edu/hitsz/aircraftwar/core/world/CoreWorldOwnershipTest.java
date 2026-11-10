package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreWorldOwnershipTest {
    @Test
    void newWorldPlacesItsOwnHeroAtTheLegacySpawn() {
        WorldView view = new CoreWorld().view();
        EntityView hero = view.getHero();

        assertEquals(LogicField.WIDTH / 2, hero.getLocationX());
        assertEquals(LogicField.HEIGHT - EntityKind.HERO_AIRCRAFT.height(), hero.getLocationY());
        assertEquals(256, hero.getLocationX());
        assertEquals(685, hero.getLocationY());
        assertEquals(EntityKind.HERO_AIRCRAFT, hero.getKind());
        assertEquals(100, hero.getWidth());
        assertEquals(83, hero.getHeight());
        assertTrue(hero.isValid());
        assertFalse(hero.isFrozen());
        assertFalse(hero.isSlowed());
        assertTrue(view.getMobEnemies().isEmpty());
        assertTrue(view.getHeroBullets().isEmpty());
        assertTrue(view.getEnemyBullets().isEmpty());
    }

    @Test
    void addedEntitiesAreCreatedInsideThatWorld() {
        CoreWorld world = new CoreWorld();
        world.addMobEnemy(30, 40, 1, 2);
        world.addHeroBullet(50, 60, 0, -3);
        world.addEnemyBullet(70, 80, 4, 5);
        WorldView view = world.view();

        EntityView mob = view.getMobEnemies().get(0);
        EntityView heroBullet = view.getHeroBullets().get(0);
        EntityView enemyBullet = view.getEnemyBullets().get(0);
        assertEquals(EntityKind.MOB_ENEMY, mob.getKind());
        assertEquals(30, mob.getLocationX());
        assertEquals(40, mob.getLocationY());
        assertEquals(75, mob.getWidth());
        assertEquals(50, mob.getHeight());
        assertTrue(mob.isValid());
        assertEquals(EntityKind.HERO_BULLET, heroBullet.getKind());
        assertEquals(50, heroBullet.getLocationX());
        assertEquals(60, heroBullet.getLocationY());
        assertEquals(10, heroBullet.getWidth());
        assertEquals(25, heroBullet.getHeight());
        assertEquals(EntityKind.ENEMY_BULLET, enemyBullet.getKind());
        assertEquals(70, enemyBullet.getLocationX());
        assertEquals(80, enemyBullet.getLocationY());
        assertEquals(10, enemyBullet.getWidth());
        assertEquals(18, enemyBullet.getHeight());
        assertFalse(heroBullet.equals(enemyBullet));
    }

    @Test
    void twoWorldsKeepSeparateHeroesAndEntities() {
        CoreWorld first = new CoreWorld();
        CoreWorld second = new CoreWorld();
        first.moveHero(12.9, 20.4);
        // 英雄落在 (12, 20)。原来的敌机会落到 (35, 41)，机身矩形和英雄重叠。
        // 速度保持不变，只把初始中心移开，这一步仍然只检验两个世界各自移动。
        first.addMobEnemy(200, 100, 5, 1);
        first.addHeroBullet(400, 60, 0, -3);
        first.addEnemyBullet(300, 80, 1, 4);
        second.addMobEnemy(200, 100, 5, 1);
        second.addHeroBullet(400, 60, 0, -3);
        second.addEnemyBullet(300, 80, 1, 4);

        WorldView moved = first.step();
        WorldView untouched = second.view();

        assertEquals(12, moved.getHero().getLocationX());
        assertEquals(20, moved.getHero().getLocationY());
        assertEquals(205, moved.getMobEnemies().get(0).getLocationX());
        assertEquals(101, moved.getMobEnemies().get(0).getLocationY());
        assertEquals(57, moved.getHeroBullets().get(0).getLocationY());
        assertEquals(301, moved.getEnemyBullets().get(0).getLocationX());
        assertEquals(84, moved.getEnemyBullets().get(0).getLocationY());
        assertEquals(256, untouched.getHero().getLocationX());
        assertEquals(685, untouched.getHero().getLocationY());
        assertTrue(untouched.getHero().isValid());
        assertEquals(200, untouched.getMobEnemies().get(0).getLocationX());
        assertEquals(100, untouched.getMobEnemies().get(0).getLocationY());
        assertEquals(60, untouched.getHeroBullets().get(0).getLocationY());
        assertFalse(untouched.getEnemyBullets().get(0).isFrozen());
        assertTrue(untouched.getHeroBullets().get(0).isValid());
        assertEquals(1, untouched.getMobEnemies().size());
        assertEquals(1, untouched.getHeroBullets().size());
        assertEquals(1, untouched.getEnemyBullets().size());
    }

    @Test
    void publicMethodsDoNotAcceptOrReturnCallerOwnedEntities() {
        // 决策 B 要求保留无参入口，并增加 long 种子构造。
        // 旧断言只有一个无参构造，锁的是“不能把实体注入世界”；种子不是实体。
        // 私有构造只接收本类自己创建的 Random，调用方不能传入。
        int noArg = 0;
        int seeded = 0;
        int privateRandom = 0;
        for (Constructor<?> constructor : CoreWorld.class.getDeclaredConstructors()) {
            Class<?>[] parameters = constructor.getParameterTypes();
            for (Class<?> parameter : parameters) {
                assertFalse(FlyingObject.class.isAssignableFrom(parameter), constructor.toString());
                assertFalse(Collection.class.isAssignableFrom(parameter), constructor.toString());
            }
            if (parameters.length == 0) {
                noArg++;
            } else if (parameters.length == 1 && parameters[0] == long.class) {
                seeded++;
            } else if (parameters.length == 1
                    && parameters[0] == Random.class
                    && Modifier.isPrivate(constructor.getModifiers())) {
                privateRandom++;
            } else {
                throw new AssertionError(constructor.toString());
            }
        }
        assertEquals(1, noArg);
        assertEquals(1, seeded);
        assertEquals(1, privateRandom);

        Map<String, Set<Integer>> addParameters = new HashMap<String, Set<Integer>>();
        for (Method method : CoreWorld.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers())) {
                continue;
            }
            assertFalse(FlyingObject.class.isAssignableFrom(method.getReturnType()), method.getName());
            assertFalse(Collection.class.isAssignableFrom(method.getReturnType()), method.getName());
            for (Class<?> parameter : method.getParameterTypes()) {
                assertFalse(FlyingObject.class.isAssignableFrom(parameter), method.getName());
                assertFalse(Collection.class.isAssignableFrom(parameter), method.getName());
            }
            if (method.getName().startsWith("add")) {
                for (Class<?> parameter : method.getParameterTypes()) {
                    assertEquals(int.class, parameter, method.getName());
                }
                addParameters.computeIfAbsent(method.getName(), name -> new HashSet<Integer>())
                        .add(method.getParameterCount());
            }
        }
        // 第五个 int 是明确的生命或威力，仍然不是调用方持有的实体。四参数入口保留。
        // 工厂入口是中心和生命三个 int，速度由工厂决定，同样不接收外部实体。
        assertEquals(Set.of(4, 5), addParameters.get("addMobEnemy"));
        assertEquals(Set.of(4, 5), addParameters.get("addHeroBullet"));
        assertEquals(Set.of(4, 5), addParameters.get("addEnemyBullet"));
        assertEquals(Set.of(3), addParameters.get("addMobEnemyFromFactory"));
        assertEquals(4, addParameters.size());
    }
}
