package ca.claytonrogers.golf12.net;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import ca.claytonrogers.golf12.logic.Constants;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

/**
 * Unit tests for {@link RoomSetup}: the RTDB data model and the secure slot
 * selection used when joining/rejoining a room.
 */
public class RoomSetupTest {

    @Test
    public void roomMapNestsPlayersAndHasNoSlashKeys() {
        Map<String, Object> room = RoomSetup.buildRoom("Alice", "client-a", 42L, 1000L);

        for (String key : room.keySet()) {
            assertFalse("RTDB setValue keys must not contain '/': " + key, key.contains("/"));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> players = (Map<String, Object>) room.get("players");
        assertNotNull(players);

        @SuppressWarnings("unchecked")
        Map<String, Object> player0 = (Map<String, Object>) players.get("0");
        assertNotNull(player0);
        assertEquals("Alice", player0.get("name"));
        assertEquals("client-a", player0.get("clientId"));
        assertEquals(Integer.valueOf(Constants.VERSION), player0.get("version"));
        assertEquals(Boolean.FALSE, player0.get("ready"));
        assertEquals(Long.valueOf(42L), room.get("seed"));
        assertEquals(Long.valueOf(1000L), room.get("createdAt"));
        assertEquals(Integer.valueOf(1), room.get("round"));
    }

    @Test
    public void roomRoundDefaultsToTheFirstRoundAndIsClamped() {
        assertEquals(1, RoomSetup.normalizeRoomRound(null));
        assertEquals(1, RoomSetup.normalizeRoomRound(0));
        assertEquals(5, RoomSetup.normalizeRoomRound(5));
        assertEquals(Constants.NUMBER_OF_ROUNDS,
                RoomSetup.normalizeRoomRound(Constants.NUMBER_OF_ROUNDS + 5));
    }

    @Test
    public void findsTheFirstMoveOfEachRound() {
        Move r1 = new Move(0, 0, Move.DRAW, -1, 1);
        Move r2 = new Move(1, 1, Move.DRAW, -1, 2);
        Move r2b = new Move(1, 1, Move.HAND, 3, 2);
        List<Move> moves = Arrays.asList(r1, r2, r2b);

        assertEquals(0, RoomSetup.firstMoveIndexOfRound(moves, 1));
        assertEquals(1, RoomSetup.firstMoveIndexOfRound(moves, 2));
        assertEquals(-1, RoomSetup.firstMoveIndexOfRound(moves, 3));
    }

    @Test
    public void clientIdReclaimsItsOwnSlot() {
        assertEquals(RoomSetup.PLAYER_0,
                RoomSetup.resolvePlayerNumber(true, "creator", "joiner", "creator"));
        assertEquals(RoomSetup.PLAYER_1,
                RoomSetup.resolvePlayerNumber(true, "creator", "joiner", "joiner"));
    }

    @Test
    public void freshClientTakesTheEmptyJoinerSlot() {
        assertEquals(RoomSetup.PLAYER_1,
                RoomSetup.resolvePlayerNumber(false, "creator", null, "newcomer"));
    }

    @Test
    public void sameNameCannotHijackTheHostSlot() {
        // A second install using the host's display name is still a different client:
        // it gets the empty joiner slot (or is rejected if that is taken).
        assertEquals(RoomSetup.PLAYER_1,
                RoomSetup.resolvePlayerNumber(false, "creator", null, "stranger"));
        assertEquals(RoomSetup.NO_SLOT,
                RoomSetup.resolvePlayerNumber(true, "creator", "joiner", "stranger"));
    }

    @Test
    public void fullRoomIsRejected() {
        assertEquals(RoomSetup.NO_SLOT,
                RoomSetup.resolvePlayerNumber(true, "creator", "joiner", "third"));
    }

    @Test
    public void unknownClientIdIsRejected() {
        assertEquals(RoomSetup.NO_SLOT,
                RoomSetup.resolvePlayerNumber(false, "creator", null, null));
    }
}
