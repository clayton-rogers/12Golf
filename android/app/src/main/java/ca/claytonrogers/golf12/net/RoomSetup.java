package ca.claytonrogers.golf12.net;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ca.claytonrogers.golf12.logic.Constants;

/**
 * Pure helpers for building, joining and round-tracking a room's Realtime Database
 * data model.
 * <p>
 * Extracted from {@link GameRoom} so the invariants that are easy to get wrong can be
 * unit-tested without Android or Firebase:
 * <ul>
 *   <li>Keys in a map passed to {@code setValue} must not contain {@code '/'}, so the
 *       players must be <b>nested</b> ({@code players -> 0}) rather than written as
 *       {@code "players/0"}.</li>
 *   <li>A rejoining client is identified by a stable {@code clientId}, never by its
 *       display name (two players may pick the same name).</li>
 *   <li>The room's current round is persisted so a client that missed the
 *       both-ready transition can detect it even before the new round has any moves.</li>
 * </ul>
 */
public final class RoomSetup {

    public static final int PLAYER_0 = 0;
    public static final int PLAYER_1 = 1;
    public static final int NO_SLOT = -1;

    private RoomSetup() {
    }

    /**
     * Builds the initial room map. Both {@code players} and the {@code 0} child are
     * nested maps; no map key contains a slash.
     */
    public static Map<String, Object> buildRoom(String playerName, String clientId, long seed, long now) {
        Map<String, Object> players = new HashMap<>();
        players.put("0", buildPlayer(playerName, clientId, now));

        Map<String, Object> room = new HashMap<>();
        room.put("createdAt", now);
        room.put("seed", seed);
        room.put("round", 1);
        room.put("players", players);
        return room;
    }

    /**
     * Normalizes the persisted room round. Rooms created before the round field
     * existed are treated as round 1, and the value is clamped to the game's round
     * range so a corrupt/hostile value cannot make a client re-deal unbounded rounds.
     */
    public static int normalizeRoomRound(Integer storedRound) {
        if (storedRound == null || storedRound < 1) {
            return 1;
        }
        return Math.min(storedRound, Constants.NUMBER_OF_ROUNDS);
    }

    /**
     * Returns the index in {@code moves} of the first move belonging to {@code round},
     * or {@code -1} if that round has no moves yet. Moves are in chronological order.
     */
    public static int firstMoveIndexOfRound(List<Move> moves, int round) {
        for (int i = 0; i < moves.size(); i++) {
            if (moves.get(i).round == round) {
                return i;
            }
        }
        return -1;
    }

    /** Builds a single player node. Keys here are plain names (no slashes). */
    public static Map<String, Object> buildPlayer(String name, String clientId, long now) {
        Map<String, Object> player = new HashMap<>();
        player.put("name", name);
        player.put("clientId", clientId);
        player.put("version", Constants.VERSION);
        player.put("ready", false);
        player.put("joinedAt", now);
        return player;
    }

    /**
     * Decides which player slot this client should occupy.
     *
     * @param player1Present  whether a {@code players/1} node already exists
     * @param player0ClientId the stable client id stored in {@code players/0} (may be null)
     * @param player1ClientId the stable client id stored in {@code players/1} (may be null)
     * @param myClientId      this install's stable client id
     * @return {@link #PLAYER_0}/{@link #PLAYER_1}, or {@link #NO_SLOT} if the room is full.
     */
    public static int resolvePlayerNumber(boolean player1Present, String player0ClientId,
                                          String player1ClientId, String myClientId) {
        if (myClientId == null) {
            return NO_SLOT;
        }
        if (player1Present && myClientId.equals(player1ClientId)) {
            return PLAYER_1; // rejoin as the original joiner
        }
        if (myClientId.equals(player0ClientId)) {
            return PLAYER_0; // rejoin as the original creator
        }
        if (!player1Present) {
            return PLAYER_1; // fresh join
        }
        return NO_SLOT; // both slots belong to other clients
    }
}
