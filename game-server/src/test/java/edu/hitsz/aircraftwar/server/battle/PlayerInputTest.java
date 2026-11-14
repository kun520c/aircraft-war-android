package edu.hitsz.aircraftwar.server.battle;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.socket.WebSocketSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class PlayerInputTest {
    private final UUID playerId = UUID.randomUUID();
    private final WebSocketSession session = mock(WebSocketSession.class);

    @Test
    void keepsOriginalConnectionAndSequenceWithoutInventingRoomSequence() {
        PlayerInput input = PlayerInput.move("room", "match", playerId, session, 42, 280.5, 620);

        assertThat(input.playerId()).isEqualTo(playerId);
        assertThat(input.session()).isSameAs(session);
        assertThat(input.seq()).isEqualTo(42);
        assertThat(input.type()).isEqualTo(PlayerInput.Type.MOVE_INPUT);
        assertThat(input.targetX()).isEqualTo(280.5);
        assertThat(input.targetY()).isEqualTo(620);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NaN", "Infinity", "-Infinity", "-0.01", "769"})
    void rejectsNonFiniteOrOutOfFieldCoordinates(String number) {
        double value = Double.parseDouble(number);
        invalid(() -> PlayerInput.move("room", "match", playerId, session, 1, value, 200));
        invalid(() -> PlayerInput.move("room", "match", playerId, session, 1, 200, value));
    }

    @Test
    void acceptsFieldEdgesButRejectsCoordinatesBeyondWidth() {
        assertThat(PlayerInput.move("room", "match", playerId, session, 1, 0, 0).targetX()).isZero();
        assertThat(PlayerInput.move("room", "match", playerId, session, 2, 512, 768).targetY())
                .isEqualTo(768);
        invalid(() -> PlayerInput.move("room", "match", playerId, session, 3, 512.01, 200));
    }

    @Test
    void acceptsDashButRejectsUnknownOrMixedPayloads() {
        assertThat(PlayerInput.dash("room", "match", playerId, session, 1).action()).isEqualTo("DASH");
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.ACTION_INPUT, null, null, "FIRE"));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.ACTION_INPUT, 10.0, null, "DASH"));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.MOVE_INPUT, 10.0, 10.0, "DASH"));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.MOVE_INPUT, null, 10.0, null));
    }

    @ParameterizedTest
    @ValueSource(longs = {Long.MIN_VALUE, -1, 0, 9_007_199_254_740_992L, Long.MAX_VALUE})
    void rejectsSequencesOutsideExistingProtocolRange(long seq) {
        invalid(() -> PlayerInput.dash("room", "match", playerId, session, seq));
    }

    @Test
    void requiresServerSuppliedIdentityAndMatch() {
        invalid(() -> PlayerInput.dash(null, "match", playerId, session, 1));
        invalid(() -> PlayerInput.dash("room", " ", playerId, session, 1));
        invalid(() -> PlayerInput.dash("room", "match", null, session, 1));
        invalid(() -> PlayerInput.dash("room", "match", playerId, null, 1));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1, null, null, null, null));
    }

    private void invalid(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(RoomManager.RoomException.class,
                error -> assertThat(error.code).isEqualTo("INVALID_INPUT"));
    }
}
