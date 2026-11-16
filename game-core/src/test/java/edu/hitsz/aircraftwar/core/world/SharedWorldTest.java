package edu.hitsz.aircraftwar.core.world;

import edu.hitsz.aircraftwar.core.LogicField;
import edu.hitsz.aircraftwar.core.entity.EntityKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SharedWorldTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private SharedWorld world(String match) {
        return SharedWorld.create(match, Arrays.asList(A, B), 900);
    }

    @Test
    void createsTwoPlayersInOneWorldWithStableIdentityAndDeclaredOrder() {
        SharedWorld world = world("match-1");
        SharedWorldView first = world.snapshot();
        assertEquals("match-1", first.getMatchId());
        assertEquals(2, first.getPlayers().size());
        assertEquals(A, first.getPlayers().get(0).getPlayerId());
        assertEquals(B, first.getPlayers().get(1).getPlayerId());
        assertEquals(1, first.getPlayers().get(0).getEntityId());
        assertEquals(2, first.getPlayers().get(1).getEntityId());
        world.applyDamage(A, 100);
        for (int i = 0; i < 2; i++) {
            PlayerAircraftView before = first.getPlayers().get(i);
            PlayerAircraftView after = world.snapshot().getPlayers().get(i);
            assertEquals(before.getPlayerId(), after.getPlayerId());
            assertEquals(before.getEntityId(), after.getEntityId());
            assertEquals(after.getAircraft(), world.playerView(after.getPlayerId()).getAircraft());
        }
    }

    @Test
    void usesCallerOrderRatherThanSortingAccountIds() {
        SharedWorld reverse = SharedWorld.create("reverse", Arrays.asList(B, A), 900);
        assertEquals(B, reverse.snapshot().getPlayers().get(0).getPlayerId());
        assertEquals(1, reverse.playerView(B).getEntityId());
        assertTrue(reverse.playerView(B).getAircraft().getLocationX()
                < reverse.playerView(A).getAircraft().getLocationX());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n"})
    void rejectsMissingMatch(String match) {
        assertThrows(IllegalArgumentException.class, () -> world(match));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3})
    void rejectsWrongPlayerCount(int count) {
        List<UUID> ids = new ArrayList<>();
        for (int i = 0; i < count; i++) ids.add(new UUID(0, i));
        List<UUID> before = new ArrayList<>(ids);
        assertThrows(IllegalArgumentException.class, () -> SharedWorld.create("m", ids, 900));
        assertEquals(before, ids);
    }

    @Test
    void rejectsNullCollectionMissingPlayersAndDuplicateAccountValues() {
        assertThrows(IllegalArgumentException.class, () -> SharedWorld.create("m", null, 900));
        assertThrows(IllegalArgumentException.class,
                () -> SharedWorld.create("m", Arrays.asList(null, B), 900));
        assertThrows(IllegalArgumentException.class,
                () -> SharedWorld.create("m", Arrays.asList(A, null), 900));
        UUID equalAccount = UUID.fromString(A.toString());
        assertThrows(IllegalArgumentException.class,
                () -> SharedWorld.create("m", Arrays.asList(A, equalAccount), 900));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void rejectsInvalidInitialHitPoints(int hp) {
        assertThrows(IllegalArgumentException.class,
                () -> SharedWorld.create("m", Arrays.asList(A, B), hp));
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 900, Integer.MAX_VALUE})
    void takesExplicitPositiveHitPointsWithoutAssumingDifficulty(int hp) {
        for (PlayerAircraftView player : SharedWorld.create("m", List.of(A, B), hp).snapshot().getPlayers()) {
            assertEquals(hp, player.getAircraft().getHp().intValue());
            assertEquals(hp, player.getAircraft().getMaxHp().intValue());
            assertTrue(player.getAircraft().isValid());
        }
    }

    @Test
    void spawnsFullLogicalRectanglesInsideFieldWithoutOverlap() {
        List<PlayerAircraftView> players = world("m").snapshot().getPlayers();
        for (PlayerAircraftView player : players) {
            EntityView aircraft = player.getAircraft();
            assertEquals(EntityKind.HERO_AIRCRAFT, aircraft.getKind());
            assertEquals(100, aircraft.getWidth());
            assertEquals(83, aircraft.getHeight());
            assertTrue(aircraft.getLocationX() - aircraft.getWidth() / 2.0 >= 0);
            assertTrue(aircraft.getLocationX() + aircraft.getWidth() / 2.0 <= LogicField.WIDTH);
            assertTrue(aircraft.getLocationY() - aircraft.getHeight() / 2.0 >= 0);
            assertTrue(aircraft.getLocationY() + aircraft.getHeight() / 2.0 <= LogicField.HEIGHT);
        }
        EntityView left = players.get(0).getAircraft();
        EntityView right = players.get(1).getAircraft();
        assertTrue(left.getLocationX() + left.getWidth() / 2.0
                < right.getLocationX() - right.getWidth() / 2.0);
        assertEquals(left.getLocationY(), right.getLocationY());
    }

    @Test
    void actualDamageAndDeathDoNotPolluteTeammateOrAnotherWorldWithSameAccounts() {
        SharedWorld first = world("first");
        SharedWorld second = world("second");
        EntityView teammate = first.playerView(B).getAircraft();
        EntityView otherA = second.playerView(A).getAircraft();
        EntityView otherB = second.playerView(B).getAircraft();
        first.applyDamage(A, 123);
        assertEquals(777, first.playerView(A).getAircraft().getHp().intValue());
        first.applyDamage(A, Integer.MAX_VALUE);
        assertEquals(0, first.playerView(A).getAircraft().getHp().intValue());
        assertFalse(first.playerView(A).getAircraft().isValid());
        assertEquals(900, first.playerView(A).getAircraft().getMaxHp().intValue());
        first.applyDamage(A, Integer.MAX_VALUE);
        assertEquals(0, first.playerView(A).getAircraft().getHp().intValue());
        assertEquals(teammate, first.playerView(B).getAircraft());
        assertEquals(otherA, second.playerView(A).getAircraft());
        assertEquals(otherB, second.playerView(B).getAircraft());
        second.applyDamage(B, 45);
        assertEquals(855, second.playerView(B).getAircraft().getHp().intValue());
        assertEquals(teammate, first.playerView(B).getAircraft());
    }

    @Test
    void snapshotsAndSinglePlayerViewsRemainHistoricalAfterWorldMutation() {
        SharedWorld world = world("m");
        SharedWorldView first = world.snapshot();
        PlayerAircraftView player = world.playerView(A);
        world.applyDamage(A, 20);
        SharedWorldView second = world.snapshot();
        assertEquals(900, first.getPlayers().get(0).getAircraft().getHp().intValue());
        assertEquals(900, player.getAircraft().getHp().intValue());
        assertEquals(880, second.getPlayers().get(0).getAircraft().getHp().intValue());
        assertNotSame(first.getPlayers().get(0).getAircraft(), second.getPlayers().get(0).getAircraft());
        assertThrows(UnsupportedOperationException.class, () -> first.getPlayers().clear());
        assertThrows(UnsupportedOperationException.class, () -> first.getPlayers().add(player));
        assertThrows(UnsupportedOperationException.class, () -> first.getPlayers().set(0, player));
    }

    @Test
    void snapshotCopiesListAndExposesOnlyFinalImmutableValueFields() {
        List<PlayerAircraftView> values = new ArrayList<>(world("m").snapshot().getPlayers());
        SharedWorldView snapshot = new SharedWorldView("m", values, List.of(), List.of(), null,
                edu.hitsz.aircraftwar.core.Difficulty.MEDIUM, 0, null, null);
        values.clear();
        assertEquals(2, snapshot.getPlayers().size());
        // 防止后续为视图引入可变实体/数组/集合元素引用；集合本身由上一测试验证。
        for (Class<?> type : Arrays.asList(PlayerAircraftView.class, EntityView.class)) {
            assertTrue(Modifier.isFinal(type.getModifiers()));
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                assertTrue(Modifier.isPrivate(field.getModifiers()));
                assertTrue(Modifier.isFinal(field.getModifiers()));
                Class<?> value = field.getType();
                assertTrue(value.isPrimitive() || value.isEnum() || value == UUID.class
                        || value == Integer.class || value == EntityView.class, field.toString());
            }
        }
    }

    @Test
    void unknownOrNullPlayerAndNegativeDamageLeaveBothPlayersUnchanged() {
        SharedWorld world = world("m");
        EntityView beforeA = world.playerView(A).getAircraft();
        EntityView beforeB = world.playerView(B).getAircraft();
        for (UUID id : Arrays.asList(null, new UUID(0, 99))) {
            assertThrows(IllegalArgumentException.class, () -> world.playerView(id));
            assertThrows(IllegalArgumentException.class, () -> world.applyDamage(id, 1));
        }
        assertThrows(IllegalArgumentException.class, () -> world.applyDamage(A, -1));
        world.applyDamage(A, 0);
        assertEquals(beforeA, world.playerView(A).getAircraft());
        assertEquals(beforeB, world.playerView(B).getAircraft());
        assertEquals(2, world.snapshot().getPlayers().size());
    }

    @Test
    void initializationFailureDoesNotPublishPartialWorldOrMutateCallerData() {
        List<UUID> ids = new ArrayList<>(Arrays.asList(A, null));
        List<SharedWorld> published = new ArrayList<>();
        assertThrows(IllegalArgumentException.class,
                () -> published.add(SharedWorld.create("m", ids, 900)));
        assertTrue(published.isEmpty());
        assertEquals(Arrays.asList(A, null), ids);
        ids.set(1, B);
        published.add(SharedWorld.create("m", ids, 900));
        Collections.reverse(ids);
        ids.clear();
        assertEquals(A, published.get(0).snapshot().getPlayers().get(0).getPlayerId());
        assertEquals(B, published.get(0).snapshot().getPlayers().get(1).getPlayerId());
    }
}
