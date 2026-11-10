package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstanceIsolationTest {
    @Test
    void twoOrdinaryHeroesDoNotShareLocationOrStatus() {
        HeroAircraft first = new HeroAircraft(256, 685);
        HeroAircraft second = new HeroAircraft(256, 685);
        assertNotSame(first, second);

        first.setLocation(10.9, -3.2);
        first.freeze(4);
        first.slow(2, 0.5);
        first.scaleSpeed(2.0);
        assertEquals(10, first.getLocationX());
        assertEquals(-3, first.getLocationY());
        assertEquals(256, second.getLocationX());
        assertEquals(685, second.getLocationY());
        assertTrue(first.isFrozen());
        assertTrue(first.isSlowed());
        assertFalse(second.isFrozen());
        assertFalse(second.isSlowed());

        first.forward();
        second.slow(1, 0.25);
        second.forward();
        assertEquals(10, first.getLocationX());
        assertEquals(-3, first.getLocationY());
        assertTrue(first.isFrozen());
        assertTrue(first.isSlowed());
        assertEquals(256, second.getLocationX());
        assertEquals(685, second.getLocationY());
        assertFalse(second.isFrozen());
        assertFalse(second.isSlowed());
    }

    @Test
    void movingOneMobDoesNotMoveTheOther() {
        MobEnemy first = new MobEnemy(100, 100, 3, 1);
        MobEnemy second = new MobEnemy(100, 100, 3, 1);
        first.freeze(2);
        first.forward();
        second.forward();
        assertEquals(100, first.getLocationX());
        assertEquals(100, first.getLocationY());
        assertTrue(first.isFrozen());
        assertEquals(103, second.getLocationX());
        assertEquals(101, second.getLocationY());
        assertFalse(second.isFrozen());
        assertFalse(second.isSlowed());
    }

    @Test
    void productionClassesHaveNoStaticFlyingObject() throws Exception {
        assertThrows(NoSuchMethodException.class, () -> HeroAircraft.class.getDeclaredMethod("getInstance"));
        assertThrows(NoSuchMethodException.class, () -> FlyingObject.class.getDeclaredMethod("getInstance"));
        for (Field field : HeroAircraft.class.getDeclaredFields()) {
            assertFalse(Modifier.isStatic(field.getModifiers()), field.getName());
        }
        for (Method method : HeroAircraft.class.getDeclaredMethods()) {
            assertFalse(Modifier.isStatic(method.getModifiers()), method.getName());
        }

        Path root = Path.of(LogicField.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertTrue(Files.isDirectory(root), root.toString());
        try (Stream<Path> paths = Files.walk(root)) {
            Iterator<Path> classFiles = paths
                    .filter(path -> path.getFileName().toString().endsWith(".class"))
                    .iterator();
            assertTrue(classFiles.hasNext(), "compiled core classes");
            while (classFiles.hasNext()) {
                Path classFile = classFiles.next();
                String relative = root.relativize(classFile).toString();
                String className = relative.substring(0, relative.length() - ".class".length())
                        .replace('/', '.')
                        .replace('\\', '.');
                Class<?> type = Class.forName(className);
                for (Field field : type.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    Class<?> fieldType = field.getType();
                    while (fieldType.isArray()) {
                        fieldType = fieldType.getComponentType();
                    }
                    assertFalse(
                            FlyingObject.class.isAssignableFrom(fieldType),
                            type.getName() + "." + field.getName());
                }
            }
        }
    }
}
