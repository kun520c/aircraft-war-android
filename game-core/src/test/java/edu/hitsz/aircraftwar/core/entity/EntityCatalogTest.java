package edu.hitsz.aircraftwar.core.entity;

import edu.hitsz.aircraftwar.core.LogicField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EntityCatalogTest {
    private static final Path SPRITE_TABLE = Path.of("..", "docs", "core-migration", "M00A_SPRITES.csv");

    @Test
    void logicFieldUsesTheDesktopWindowSize() {
        assertEquals(512, LogicField.WIDTH);
        assertEquals(768, LogicField.HEIGHT);
    }

    @ParameterizedTest(name = "{0}")
    @CsvFileSource(files = "../docs/core-migration/M00A_SPRITES.csv", numLinesToSkip = 1)
    void spriteDimensionsAndCategoriesMatchTheBaseline(
            String legacyClass, String imagePath, int width, int height) {
        assertTrue(imagePath.startsWith("src/images/") && imagePath.endsWith(".png"), imagePath);
        EntityKind kind = EntityKind.fromLegacyClass(legacyClass);
        assertEquals(legacyClass, kind.legacyClassName());
        assertEquals(width, kind.width(), "width");
        assertEquals(height, kind.height(), "height");
        assertEquals(categoryFromLegacyPackage(legacyClass), kind.category());
        assertEquals(kind.category() == EntityCategory.AIRCRAFT, kind.isAircraft());
    }

    @Test
    void catalogMatchesEverySpriteRowExactlyOnce() throws IOException {
        List<String> lines = Files.readAllLines(SPRITE_TABLE, StandardCharsets.UTF_8);
        assertEquals("legacy_class,image_path,width,height", lines.get(0));
        List<String[]> rows = new ArrayList<String[]>();
        for (int i = 1; i < lines.size(); i++) {
            if (!lines.get(i).isEmpty()) {
                rows.add(lines.get(i).split(",", -1));
            }
        }

        assertEquals(13, rows.size());
        assertEquals(13, EntityKind.values().length);
        Set<String> seen = new HashSet<String>();
        for (String[] row : rows) {
            assertEquals(4, row.length);
            EntityKind kind = EntityKind.fromLegacyClass(row[0]);
            assertTrue(seen.add(row[0]), row[0]);
            assertEquals(Integer.parseInt(row[2]), kind.width());
            assertEquals(Integer.parseInt(row[3]), kind.height());
        }
        for (EntityKind kind : EntityKind.values()) {
            assertTrue(seen.contains(kind.legacyClassName()), kind.name());
        }
    }

    private static EntityCategory categoryFromLegacyPackage(String legacyClass) {
        if (legacyClass.startsWith("edu.hitsz.aircraft.")) {
            return EntityCategory.AIRCRAFT;
        }
        if (legacyClass.startsWith("edu.hitsz.bullet.")) {
            return EntityCategory.BULLET;
        }
        if (legacyClass.startsWith("edu.hitsz.prop.")) {
            return EntityCategory.PROP;
        }
        throw new IllegalArgumentException(legacyClass);
    }
}
