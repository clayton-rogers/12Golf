package ca.claytonrogers.golf12.net;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import ca.claytonrogers.golf12.logic.Deck;
import ca.claytonrogers.golf12.logic.GolfGame;
import ca.claytonrogers.golf12.logic.Hand;
import ca.claytonrogers.golf12.logic.State;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link MoveReplayer} — the pure core of the network protocol.
 * <p>
 * These tests use two lockstep games (same seed) to verify the replay invariants that keep two
 * clients in sync:
 * <ul>
 *   <li>an opponent's move is applied,</li>
 *   <li>one's own move is skipped (it was already applied locally),</li>
 *   <li>a move whose turn does not match the current turn is NOT applied (desync detector),</li>
 *   <li>a move from a different round is NOT applied (round filter),</li>
 *   <li>moves arriving after game over are skipped,</li>
 *   <li>a full round of alternating moves keeps both clients in identical states,</li>
 *   <li>a new-round move pushed before the slower client re-deals IS still applied,</li>
 *   <li>a game rebuilt from full history (rejoin, own moves included) matches the live game.</li>
 * </ul>
 */
public class MoveReplayerTest {

    private static final long SEED = 20241124L;

    private static final class Game {
        final Random random;
        State state;
        GolfGame game;

        Game(long seed) {
            random = new Random(seed);
            state = new State(2, random);
            game = new GolfGame(state, random);
        }

        /** Re-deals a new round from the same continued {@link Random} (deterministic). */
        void redeal() {
            state = new State(2, random);
            game = new GolfGame(state, random);
        }
    }

    // ------------------------------------------------------------------
    // Helpers (mirrors GolfGameTest's fingerprint)
    // ------------------------------------------------------------------

    private static String fingerprint(State state, GolfGame game) {
        StringBuilder sb = new StringBuilder();
        for (int p = 0; p < state.getNumberOfPlayers(); p++) {
            for (int i = 0; i < 12; i++) {
                ca.claytonrogers.golf12.logic.Card card = state.getPlayerHands()[p].getCard(i);
                sb.append(card.value).append(card.isFaceUp ? 'u' : 'd').append(card.suit).append(',');
            }
        }
        sb.append('|').append(deckFingerprint(state.getDiscardPile()));
        sb.append('|').append(deckFingerprint(state.getDrawPile()));
        sb.append('|').append(game.getPlayerTurn()).append('|').append(game.getGameState());
        return sb.toString();
    }

    private static String deckFingerprint(Deck deck) {
        List<ca.claytonrogers.golf12.logic.Card> cards = new ArrayList<>();
        while (deck.size() > 0) {
            cards.add(deck.pop());
        }
        for (int i = cards.size() - 1; i >= 0; i--) {
            deck.push(cards.get(i));
        }
        StringBuilder sb = new StringBuilder();
        for (ca.claytonrogers.golf12.logic.Card card : cards) {
            sb.append(card.value).append(card.suit).append(card.isFaceUp ? 'u' : 'd').append(',');
        }
        return sb.toString();
    }

    private static int firstFaceDown(Game g) {
        Hand hand = g.state.getPlayerHands()[g.game.getPlayerTurn()];
        for (int i = 0; i < 12; i++) {
            if (!hand.getCard(i).isFaceUp) {
                return i;
            }
        }
        return -1;
    }

    /**
     * Plays one full turn (draw → discard → flip) for the current player on a local game and
     * returns the tagged moves that turn would generate in the room's moves node.
     */
    private static List<Move> playTurn(Game g, int round) {
        int turn = g.game.getPlayerTurn();
        List<Move> moves = new ArrayList<>();
        g.game.chooseDrawPile();
        moves.add(new Move(turn, turn, Move.DRAW, -1, round));
        g.game.chooseDiscardPile();
        moves.add(new Move(turn, turn, Move.DISCARD, -1, round));
        int fd = firstFaceDown(g);
        g.game.chooseHandCard(fd);
        moves.add(new Move(turn, turn, Move.HAND, fd, round));
        return moves;
    }

    // ------------------------------------------------------------------
    // Tests
    // ------------------------------------------------------------------

    @Test
    public void opponentMoveIsApplied() {
        Game p0 = new Game(SEED);
        Game p1 = new Game(SEED);

        int turn = p0.game.getPlayerTurn();
        Game mover = (turn == 0) ? p0 : p1;
        Game observer = (turn == 0) ? p1 : p0;
        int observerNum = 1 - turn;

        List<Move> moves = playTurn(mover, 1);
        int applied = MoveReplayer.applyMoves(observer.game, moves, 0, observerNum, 1);

        assertEquals(moves.size(), applied);
        assertEquals(fingerprint(p0.state, p0.game), fingerprint(p1.state, p1.game));
    }

    @Test
    public void ownMoveIsSkipped() {
        Game g = new Game(SEED);
        // It is this client's turn; a move from itself must not be re-applied.
        int myNum = g.game.getPlayerTurn();
        String before = fingerprint(g.state, g.game);

        List<Move> moves = new ArrayList<>();
        moves.add(new Move(myNum, myNum, Move.DRAW, -1, 1));

        int applied = MoveReplayer.applyMoves(g.game, moves, 0, myNum, 1);

        assertEquals(1, applied); // counted as processed
        assertEquals(before, fingerprint(g.state, g.game)); // but NOT applied
    }

    @Test
    public void turnMismatchIsNotApplied() {
        Game g = new Game(SEED);
        int myNum = g.game.getPlayerTurn();
        String before = fingerprint(g.state, g.game);

        // A move from the opponent that claims a turn that is NOT the current turn → desync.
        int opponentNum = 1 - myNum;
        List<Move> moves = new ArrayList<>();
        moves.add(new Move(opponentNum, opponentNum, Move.DRAW, -1, 1));

        int applied = MoveReplayer.applyMoves(g.game, moves, 0, myNum, 1);

        assertEquals(1, applied); // counted as processed
        assertEquals(before, fingerprint(g.state, g.game)); // but NOT applied (turn mismatch)
    }

    @Test
    public void movesAfterGameOverAreSkipped() {
        Game p0 = new Game(SEED);
        Game p1 = new Game(SEED);
        List<Move> allMoves = new ArrayList<>();
        int p0Applied = 0;
        int p1Applied = 0;

        int turns = 0;
        while (!p0.game.isGameOver() && turns < 30) {
            int turn = p0.game.getPlayerTurn();
            Game mover = (turn == 0) ? p0 : p1;
            List<Move> tm = playTurn(mover, 1);
            allMoves.addAll(tm);
            if (turn == 0) {
                p1Applied = MoveReplayer.applyMoves(p1.game, allMoves, p1Applied, 1, 1);
            } else {
                p0Applied = MoveReplayer.applyMoves(p0.game, allMoves, p0Applied, 0, 1);
            }
            turns++;
        }

        assertTrue(p0.game.isGameOver());
        String before = fingerprint(p0.state, p0.game);

        // A stray move after game over must be ignored.
        allMoves.add(new Move(0, 0, Move.DRAW, -1, 1));
        int applied = MoveReplayer.applyMoves(p0.game, allMoves, allMoves.size() - 1, 0, 1);

        assertEquals(allMoves.size(), applied);
        assertEquals(before, fingerprint(p0.state, p0.game));
    }

    @Test
    public void invalidMovesAreSkippedWithoutThrowing() {
        Game g = new Game(SEED);
        int myNum = g.game.getPlayerTurn();
        String before = fingerprint(g.state, g.game);

        List<Move> moves = new ArrayList<>();
        moves.add(new Move(1 - myNum, myNum, "not-a-move", -1, 1)); // unknown type
        moves.add(new Move(1 - myNum, myNum, Move.HAND, 99, 1));    // out-of-range index
        moves.add(new Move(1 - myNum, myNum, Move.DRAW, 4, 1));     // pile move with an index

        int applied = MoveReplayer.applyMoves(g.game, moves, 0, myNum, 1);

        assertEquals(moves.size(), applied);
        assertEquals(before, fingerprint(g.state, g.game));
    }

    @Test
    public void fullRoundStaysInSync() {
        Game p0 = new Game(SEED);
        Game p1 = new Game(SEED);
        List<Move> allMoves = new ArrayList<>();
        int p0Applied = 0;
        int p1Applied = 0;

        int turns = 0;
        while (!p0.game.isGameOver() && turns < 30) {
            int turn = p0.game.getPlayerTurn();
            Game mover = (turn == 0) ? p0 : p1;
            List<Move> tm = playTurn(mover, 1);
            allMoves.addAll(tm);

            // The observer replays everything up to now (its own moves are skipped).
            if (turn == 0) {
                p1Applied = MoveReplayer.applyMoves(p1.game, allMoves, p1Applied, 1, 1);
            } else {
                p0Applied = MoveReplayer.applyMoves(p0.game, allMoves, p0Applied, 0, 1);
            }

            // After every turn, both clients must be in identical states.
            assertEquals("Desync after turn " + turns,
                    fingerprint(p0.state, p0.game), fingerprint(p1.state, p1.game));
            turns++;
        }

        assertTrue(p0.game.isGameOver());
        assertEquals(p1.game.isGameOver(), p0.game.isGameOver());
        assertEquals(java.util.Arrays.toString(p0.game.getScores()),
                java.util.Arrays.toString(p1.game.getScores()));
    }

    @Test
    public void newRoundMovePushedBeforeRedealIsApplied() {
        // Round 1: play a full game to game over (correct lockstep — each client plays
        // its own turn locally and replays the opponent's turn).
        Game p0 = new Game(SEED);
        Game p1 = new Game(SEED);
        List<Move> allMoves = new ArrayList<>();
        int p0Applied = 0;
        int p1Applied = 0;
        int turns = 0;
        while (!p0.game.isGameOver() && turns < 30) {
            int turn = p0.game.getPlayerTurn();
            Game mover = (turn == 0) ? p0 : p1;
            List<Move> tm = playTurn(mover, 1);
            allMoves.addAll(tm);
            if (turn == 0) {
                p1Applied = MoveReplayer.applyMoves(p1.game, allMoves, p1Applied, 1, 1);
            } else {
                p0Applied = MoveReplayer.applyMoves(p0.game, allMoves, p0Applied, 0, 1);
            }
            turns++;
        }
        assertTrue(p0.game.isGameOver());

        // Both clients re-deal round 2 from the same continued Random.
        p0.redeal();
        p1.redeal();
        assertEquals(fingerprint(p0.state, p0.game), fingerprint(p1.state, p1.game));

        // The race: the player whose turn it is in round 2 pushed a move BEFORE the
        // other client re-dealt. That move is already present in allMoves.
        int turn = p0.game.getPlayerTurn();
        Game mover = (turn == 0) ? p0 : p1;
        Game observer = (turn == 0) ? p1 : p0;
        int observerNum = 1 - turn;

        mover.game.chooseDrawPile();
        allMoves.add(new Move(turn, turn, Move.DRAW, -1, 2));

        // The observer (just re-dealt) starts replaying from the first round-2 move.
        int firstOfRound2 = allMoves.size() - 1;
        int observerApplied = MoveReplayer.applyMoves(observer.game, allMoves, firstOfRound2, observerNum, 2);

        // The round-2 move must have been applied, not skipped.
        assertEquals(allMoves.size(), observerApplied);
        assertEquals(fingerprint(p0.state, p0.game), fingerprint(p1.state, p1.game));
    }

    @Test
    public void catchUpAfterMissedTransitionAppliesTheNewRoundsMoves() {
        // Play round 1 to game over on both clients (normal lockstep).
        Game p0 = new Game(SEED);
        Game p1 = new Game(SEED);
        List<Move> allMoves = new ArrayList<>();
        int p0Applied = 0;
        int p1Applied = 0;
        int turns = 0;
        while (!p0.game.isGameOver() && turns < 30) {
            int turn = p0.game.getPlayerTurn();
            Game mover = (turn == 0) ? p0 : p1;
            List<Move> tm = playTurn(mover, 1);
            allMoves.addAll(tm);
            if (turn == 0) {
                p1Applied = MoveReplayer.applyMoves(p1.game, allMoves, p1Applied, 1, 1);
            } else {
                p0Applied = MoveReplayer.applyMoves(p0.game, allMoves, p0Applied, 0, 1);
            }
            turns++;
        }
        assertTrue(p0.game.isGameOver());
        int firstOfRound2 = allMoves.size();

        // Both clients re-deal round 2. (The "away" client in the real bug misses
        // this snapshot, so it is reconstructed from history below.)
        p0.redeal();
        p1.redeal();
        assertEquals(fingerprint(p0.state, p0.game), fingerprint(p1.state, p1.game));

        int turn = p0.game.getPlayerTurn();
        Game live = (turn == 0) ? p0 : p1;
        int awayNum = 1 - turn;

        // The present player completes a full turn while the other client is away.
        // This includes the hand-card move that advances the turn.
        allMoves.addAll(playTurn(live, 2));

        // Simulate the away client's catch-up: rebuild through round 1, re-deal
        // round 2 from the same continued Random, then replay every round-2 move
        // (including the present player's) on the fresh deal.
        Game away = new Game(SEED);
        MoveReplayer.applyMoves(away.game, allMoves, 0, awayNum, 1, true);
        away.redeal();
        int applied = MoveReplayer.applyMoves(
                away.game, allMoves, firstOfRound2, awayNum, 2, true);

        assertEquals(allMoves.size(), applied);
        assertEquals(fingerprint(live.state, live.game), fingerprint(away.state, away.game));
    }

    @Test
    public void rebuildFromHistoryMatchesLiveGame() {
        // Play a full round of lockstep between two clients.
        Game p0 = new Game(SEED);
        Game p1 = new Game(SEED);
        List<Move> allMoves = new ArrayList<>();
        int p0Applied = 0;
        int p1Applied = 0;
        int turns = 0;
        while (!p0.game.isGameOver() && turns < 30) {
            int turn = p0.game.getPlayerTurn();
            Game mover = (turn == 0) ? p0 : p1;
            List<Move> tm = playTurn(mover, 1);
            allMoves.addAll(tm);
            if (turn == 0) {
                p1Applied = MoveReplayer.applyMoves(p1.game, allMoves, p1Applied, 1, 1);
            } else {
                p0Applied = MoveReplayer.applyMoves(p0.game, allMoves, p0Applied, 0, 1);
            }
            turns++;
        }
        assertTrue(p0.game.isGameOver());

        // Both re-deal round 2 and play a few turns.
        p0.redeal();
        p1.redeal();
        for (int t = 0; t < 5 && !p0.game.isGameOver(); t++) {
            int turn = p0.game.getPlayerTurn();
            Game mover = (turn == 0) ? p0 : p1;
            List<Move> tm = playTurn(mover, 2);
            allMoves.addAll(tm);
            if (turn == 0) {
                p1Applied = MoveReplayer.applyMoves(p1.game, allMoves, p1Applied, 1, 2);
            } else {
                p0Applied = MoveReplayer.applyMoves(p0.game, allMoves, p0Applied, 0, 2);
            }
        }
        String liveFingerprint = fingerprint(p0.state, p0.game);

        // Simulate a rejoin after process death: a FRESH game from the same seed,
        // rebuilt by replaying the full history INCLUDING the rejoiner's own moves,
        // one round at a time (fresh deal per round from the continued Random).
        int maxRound = 1;
        for (Move m : allMoves) {
            maxRound = Math.max(maxRound, m.round);
        }
        Game rejoiner = new Game(SEED); // fresh deal of round 1
        int applied = MoveReplayer.applyMoves(rejoiner.game, allMoves, 0, 0, 1, true);
        for (int r = 2; r <= maxRound; r++) {
            rejoiner.redeal(); // fresh deal of round r from the continued Random
            int firstOfRound = allMoves.size();
            for (int i = 0; i < allMoves.size(); i++) {
                if (allMoves.get(i).round == r) {
                    firstOfRound = i;
                    break;
                }
            }
            applied = MoveReplayer.applyMoves(rejoiner.game, allMoves, firstOfRound, 0, r, true);
        }

        // The rebuilt game must be bit-for-bit identical to the live game.
        assertEquals(liveFingerprint, fingerprint(rejoiner.state, rejoiner.game));
    }
}
