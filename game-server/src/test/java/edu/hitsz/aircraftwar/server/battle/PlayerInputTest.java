package edu.hitsz.aircraftwar.server.battle;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
        PlayerInput input = PlayerInput.move("room", "match", playerId, session, 42, 0.6, -0.8);

        assertThat(input.roomId()).isEqualTo("room");
        assertThat(input.matchId()).isEqualTo("match");
        assertThat(input.playerId()).isEqualTo(playerId);
        assertThat(input.session()).isSameAs(session);
        assertThat(input.seq()).isEqualTo(42);
        assertThat(input.type()).isEqualTo(PlayerInput.Type.MOVE_INPUT);
        assertThat(input.axisX()).isEqualTo(0.6);
        assertThat(input.axisY()).isEqualTo(-0.8);
        assertThat(input.action()).isNull();
    }

    @ParameterizedTest
    @CsvSource({"-1, 0", "1, 0", "0, -1", "0, 1"})
    void acceptsLeftRightUpAndDown(double axisX, double axisY) {
        assertAxesPreserved(axisX, axisY);
    }

    @ParameterizedTest
    @CsvSource({"-1, -1", "-1, 1", "1, -1", "1, 1"})
    void preservesDiagonalsBeyondUnitCircleForB06Normalization(double axisX, double axisY) {
        assertAxesPreserved(axisX, axisY);
    }

    @ParameterizedTest
    @CsvSource({"0.6, -0.8", "0.2, 0.7", "-0.3, 0.4", "0.03, -0.04", "0.1, 0", "0.1001, 0"})
    void preservesArbitraryAnglesAndMagnitudesWithoutApplyingDeadZoneOrSpeed(double axisX, double axisY) {
        assertAxesPreserved(axisX, axisY);
    }

    @Test
    void acceptsZeroVectorAsStopIntent() {
        assertAxesPreserved(0, 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NaN", "Infinity", "-Infinity"})
    void rejectsNonFiniteComponentsOnEitherAxis(String number) {
        double value = Double.parseDouble(number);
        invalid(() -> PlayerInput.move("room", "match", playerId, session, 1, value, 0));
        invalid(() -> PlayerInput.move("room", "match", playerId, session, 1, 0, value));
    }

    @ParameterizedTest
    @ValueSource(doubles = {-1.0000000000000002, 1.0000000000000002, -2, 2, 512, 768})
    void rejectsComponentsOutsideInclusiveUnitRange(double value) {
        invalid(() -> PlayerInput.move("room", "match", playerId, session, 1, value, 0));
        invalid(() -> PlayerInput.move("room", "match", playerId, session, 1, 0, value));
    }

    @Test
    void acceptsDashButRejectsUnknownOrMixedPayloads() {
        PlayerInput dash = PlayerInput.dash("room", "match", playerId, session, 1);
        assertThat(dash.type()).isEqualTo(PlayerInput.Type.ACTION_INPUT);
        assertThat(dash.action()).isEqualTo("DASH");
        assertThat(dash.axisX()).isNull();
        assertThat(dash.axisY()).isNull();
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.ACTION_INPUT, null, null, "FIRE"));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.ACTION_INPUT, null, null, null));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.ACTION_INPUT, 0.0, null, "DASH"));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.ACTION_INPUT, null, 0.0, "DASH"));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.ACTION_INPUT, 0.0, 0.0, "DASH"));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.MOVE_INPUT, 0.6, -0.8, "DASH"));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.MOVE_INPUT, null, 0.0, null));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1,
                PlayerInput.Type.MOVE_INPUT, 0.0, null, null));
    }

    @ParameterizedTest
    @ValueSource(longs = {1, 9_007_199_254_740_991L})
    void acceptsExistingSequenceBoundsForBothTypes(long seq) {
        assertThat(PlayerInput.move("room", "match", playerId, session, seq, 0, 0).seq()).isEqualTo(seq);
        assertThat(PlayerInput.dash("room", "match", playerId, session, seq).seq()).isEqualTo(seq);
    }

    @ParameterizedTest
    @ValueSource(longs = {Long.MIN_VALUE, -1, 0, 9_007_199_254_740_992L, Long.MAX_VALUE})
    void rejectsSequencesOutsideExistingProtocolRange(long seq) {
        invalid(() -> PlayerInput.move("room", "match", playerId, session, seq, 0, 0));
        invalid(() -> PlayerInput.dash("room", "match", playerId, session, seq));
    }

    @Test
    void requiresServerSuppliedIdentityAndMatch() {
        invalid(() -> PlayerInput.dash(null, "match", playerId, session, 1));
        invalid(() -> PlayerInput.dash(" ", "match", playerId, session, 1));
        invalid(() -> PlayerInput.dash("room", null, playerId, session, 1));
        invalid(() -> PlayerInput.dash("room", " ", playerId, session, 1));
        invalid(() -> PlayerInput.dash("room", "match", null, session, 1));
        invalid(() -> PlayerInput.dash("room", "match", playerId, null, 1));
        invalid(() -> PlayerInput.move(null, "match", playerId, session, 1, 0, 0));
        invalid(() -> PlayerInput.move(" ", "match", playerId, session, 1, 0, 0));
        invalid(() -> PlayerInput.move("room", null, playerId, session, 1, 0, 0));
        invalid(() -> PlayerInput.move("room", " ", playerId, session, 1, 0, 0));
        invalid(() -> PlayerInput.move("room", "match", null, session, 1, 0, 0));
        invalid(() -> PlayerInput.move("room", "match", playerId, null, 1, 0, 0));
        invalid(() -> new PlayerInput("room", "match", playerId, session, 1, null, null, null, null));
    }

    private void assertAxesPreserved(double axisX, double axisY) {
        PlayerInput input = PlayerInput.move("room", "match", playerId, session, 1, axisX, axisY);
        assertThat(input.type()).isEqualTo(PlayerInput.Type.MOVE_INPUT);
        assertThat(input.axisX()).isEqualTo(axisX);
        assertThat(input.axisY()).isEqualTo(axisY);
        assertThat(input.action()).isNull();
    }

    private void invalid(Runnable operation) {
        assertThatThrownBy(operation::run).isInstanceOfSatisfying(RoomManager.RoomException.class,
                error -> assertThat(error.code).isEqualTo("INVALID_INPUT"));
    }
}
