package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.entity.EntityKind;
import edu.hitsz.aircraftwar.core.entity.FlyingObject;
import edu.hitsz.aircraftwar.core.entity.HeroAircraft;
import edu.hitsz.aircraftwar.core.entity.MobEnemy;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreWorldViewTest {
    @Test
    void viewListsUseAnUnmodifiableCopyAndRejectModification() throws Exception {
        CoreWorld world = new CoreWorld();
        world.addMobEnemy(10, 20, 0, 0);
        world.addMobEnemy(30, 40, 0, 0);
        world.addHeroBullet(50, 60, 0, 0);
        world.addEnemyBullet(70, 80, 0, 0);
        WorldView view = world.view();

        Class<?> unmodifiableList = Collections.unmodifiableList(new ArrayList<EntityView>()).getClass();
        assertEquals(unmodifiableList, view.getMobEnemies().getClass());
        assertEquals(unmodifiableList, view.getHeroBullets().getClass());
        assertEquals(unmodifiableList, view.getEnemyBullets().getClass());
        assertEquals(EntityKind.MOB_ENEMY, view.getMobEnemies().get(0).getKind());
        assertEquals(10, view.getMobEnemies().get(0).getLocationX());
        assertEquals(30, view.getMobEnemies().get(1).getLocationX());

        assertThrows(UnsupportedOperationException.class, () -> view.getMobEnemies().add(view.getHero()));
        assertThrows(UnsupportedOperationException.class, () -> view.getMobEnemies().set(0, view.getHero()));
        assertThrows(UnsupportedOperationException.class, () -> view.getMobEnemies().remove(0));
        assertThrows(UnsupportedOperationException.class, view.getMobEnemies()::clear);
        assertThrows(UnsupportedOperationException.class, () -> view.getHeroBullets().iterator().remove());
        assertThrows(UnsupportedOperationException.class, () -> view.getEnemyBullets().clear());
        assertEquals(2, world.view().getMobEnemies().size());
        assertEquals(10, world.view().getMobEnemies().get(0).getLocationX());
        assertEquals(1, world.view().getHeroBullets().size());
        assertEquals(1, world.view().getEnemyBullets().size());

        @SuppressWarnings("unchecked")
        List<MobEnemy> internal = (List<MobEnemy>) field("mobEnemies").get(world);
        assertNotSame(internal, view.getMobEnemies());
        internal.add(new MobEnemy(9, 9, 1, 1));
        assertEquals(2, view.getMobEnemies().size());
        assertEquals(3, world.view().getMobEnemies().size());
    }

    @Test
    void oldViewDoesNotFollowLaterMovementOrStatusChanges() throws Exception {
        CoreWorld world = new CoreWorld();
        world.moveHero(30.2, 40.8);
        // 英雄随后停在 (80, 90)。原来的敌机第一步就会落到 (105, 104)，机身和英雄重叠。
        // 速度仍是 (5, 4)，只改初始中心，冻结和减速的步数判断不变。
        world.addMobEnemy(300, 500, 5, 4);
        world.addHeroBullet(10, 20, 1, 1);
        world.addEnemyBullet(15, 25, 2, 2);
        HeroAircraft hero = (HeroAircraft) field("hero").get(world);
        hero.freeze(2);
        hero.slow(2, 0.5);
        WorldView before = world.view();

        world.moveHero(80.1, 90.9);
        WorldView afterMove = world.step();
        WorldView afterFreeze = world.step();
        WorldView moving = world.step();
        WorldView slowed = world.step();

        assertEquals(30, before.getHero().getLocationX());
        assertEquals(40, before.getHero().getLocationY());
        assertTrue(before.getHero().isFrozen());
        assertTrue(before.getHero().isSlowed());
        assertTrue(before.getHero().isValid());
        assertEquals(300, before.getMobEnemies().get(0).getLocationX());
        assertEquals(500, before.getMobEnemies().get(0).getLocationY());
        assertEquals(10, before.getHeroBullets().get(0).getLocationX());
        assertEquals(20, before.getHeroBullets().get(0).getLocationY());
        assertEquals(15, before.getEnemyBullets().get(0).getLocationX());
        assertEquals(25, before.getEnemyBullets().get(0).getLocationY());

        assertEquals(80, afterMove.getHero().getLocationX());
        assertEquals(90, afterMove.getHero().getLocationY());
        assertTrue(afterMove.getHero().isFrozen());
        assertTrue(afterMove.getHero().isSlowed());
        assertFalse(afterFreeze.getHero().isFrozen());
        assertTrue(afterFreeze.getHero().isSlowed());
        assertFalse(moving.getHero().isFrozen());
        assertTrue(moving.getHero().isSlowed());
        assertFalse(slowed.getHero().isSlowed());
        assertEquals(320, slowed.getMobEnemies().get(0).getLocationX());
        assertEquals(516, slowed.getMobEnemies().get(0).getLocationY());
        assertPositionUnchanged(before.getMobEnemies().get(0), 300, 500);
    }

    @Test
    void callerSuppliedListDoesNotAliasTheSnapshot() {
        EntityView hero = new CoreWorld().view().getHero();
        List<EntityView> supplied = new ArrayList<>();
        supplied.add(new EntityView(EntityKind.MOB_ENEMY, 1, 2, 75, 50, true, false, false));
        WorldView view = new WorldView(hero, supplied, new ArrayList<>(), new ArrayList<>());
        supplied.clear();
        supplied.add(new EntityView(EntityKind.HERO_BULLET, 9, 9, 10, 25, false, true, true));

        assertEquals(1, view.getMobEnemies().size());
        assertEquals(EntityKind.MOB_ENEMY, view.getMobEnemies().get(0).getKind());
        assertEquals(1, view.getMobEnemies().get(0).getLocationX());
        assertTrue(view.getHeroBullets().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> view.getMobEnemies().add(hero));
    }

    @Test
    void validFrozenAndSlowedFlagsAreCopiedValues() throws Exception {
        CoreWorld world = new CoreWorld();
        HeroAircraft hero = (HeroAircraft) field("hero").get(world);
        WorldView alive = world.view();
        hero.vanish();
        hero.freeze(Integer.MAX_VALUE);
        hero.slow(1, 0.5);
        WorldView changed = world.view();

        assertTrue(alive.getHero().isValid());
        assertFalse(alive.getHero().isFrozen());
        assertFalse(alive.getHero().isSlowed());
        assertFalse(changed.getHero().isValid());
        assertTrue(changed.getHero().isFrozen());
        assertTrue(changed.getHero().isSlowed());
        assertEquals(EntityKind.HERO_AIRCRAFT, changed.getHero().getKind());
        assertEquals(100, changed.getHero().getWidth());
        assertEquals(83, changed.getHero().getHeight());
    }

    @Test
    void externalApiCannotObtainOrInjectAMutableEntity() throws Exception {
        for (Class<?> type : new Class<?>[] {CoreWorld.class, WorldView.class, EntityView.class}) {
            assertTrue(Modifier.isFinal(type.getModifiers()), type.getName());
            for (Method method : type.getDeclaredMethods()) {
                assertFalse(FlyingObject.class.isAssignableFrom(method.getReturnType()), method.getName());
                if (type != CoreWorld.class) {
                    assertFalse(method.getName().startsWith("set"), type.getSimpleName() + "." + method.getName());
                }
                if (Modifier.isPublic(method.getModifiers())) {
                    for (Class<?> parameter : method.getParameterTypes()) {
                        assertFalse(FlyingObject.class.isAssignableFrom(parameter), method.getName());
                    }
                }
                assertGenericReturnIsNotFlyingObject(method);
            }
            for (Field field : type.getDeclaredFields()) {
                assertTrue(Modifier.isPrivate(field.getModifiers()), field.getName());
                assertFalse(Modifier.isStatic(field.getModifiers()), field.getName());
                if (type == CoreWorld.class) {
                    continue;
                }
                assertTrue(Modifier.isFinal(field.getModifiers()), field.getName());
                assertFalse(FlyingObject.class.isAssignableFrom(field.getType()), field.getName());
                Class<?> element = field.getType();
                while (element.isArray()) {
                    element = element.getComponentType();
                }
                assertFalse(FlyingObject.class.isAssignableFrom(element), field.getName());
            }
        }

        CoreWorld first = new CoreWorld();
        CoreWorld second = new CoreWorld();
        HeroAircraft firstHero = (HeroAircraft) field("hero").get(first);
        HeroAircraft secondHero = (HeroAircraft) field("hero").get(second);
        assertNotSame(firstHero, secondHero);
        firstHero.setLocation(4.8, 6.2);
        assertEquals(4, first.view().getHero().getLocationX());
        assertEquals(6, first.view().getHero().getLocationY());
        assertEquals(256, second.view().getHero().getLocationX());
        assertEquals(685, second.view().getHero().getLocationY());
    }

    private static void assertPositionUnchanged(EntityView entity, int x, int y) {
        assertEquals(x, entity.getLocationX());
        assertEquals(y, entity.getLocationY());
    }

    private static Field field(String name) throws Exception {
        Field field = CoreWorld.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void assertGenericReturnIsNotFlyingObject(Method method) {
        Type type = method.getGenericReturnType();
        if (!(type instanceof ParameterizedType)) {
            return;
        }
        for (Type argument : ((ParameterizedType) type).getActualTypeArguments()) {
            if (argument instanceof Class<?>) {
                assertFalse(FlyingObject.class.isAssignableFrom((Class<?>) argument), method.getName());
            }
        }
    }
}
