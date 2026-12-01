package ca.claytonrogers.golf12.logic;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Random;

/**
 * The heuristic "brain" of the single-player computer opponent.
 * <p>
 * This class is deliberately pure JVM code (no Android/Firebase imports) so its decisions
 * can be unit-tested and so the CPU can be reused by any front end.
 * <p>
 * The CPU only uses information a human could see: its own face-up cards, the opponent's
 * face-up cards, the top of the discard pile, the drawn card while it is being considered,
 * and the cards it has already seen (light card counting). It never reads the values of
 * face-down cards or the hidden draw pile.
 * <p>
 * The heuristics in broad strokes:
 * <ul>
 *   <li>Finish a pair whenever possible (pairs cancel, and a pair of kings is -2).</li>
 *   <li>Prefer improving the estimated final score over merely revealing cards, but treat
 *       face-down cards as lifelines that are worth uncovering.</li>
 *   <li>Avoid discarding a card the opponent can immediately pair up.</li>
 *   <li>Count seen cards so scarce ranks are matched less optimistically.</li>
 *   <li>When a round can be ended, rush it if the CPU is ahead and delay it if it is
 *       behind — until it has delayed for too many turns, then end anyway.</li>
 * </ul>
 */
public final class CpuPlayer {

    /** A single action the CPU wants to take. */
    public enum Type {
        /** Take the draw pile (waiting for draw selection). */
        DRAW,
        /** Take the discard pile, or reject the drawn card (draw selected). */
        DISCARD,
        /** Put the held card into a hand slot. */
        KEEP,
        /** Turn a face-down hand card face up. */
        FLIP
    }

    /** An immutable CPU decision. */
    public static final class Action {
        public final Type type;
        public final int cardIndex;

        private Action(Type type, int cardIndex) {
            this.type = type;
            this.cardIndex = cardIndex;
        }

        public static Action draw() {
            return new Action(Type.DRAW, -1);
        }

        public static Action discard() {
            return new Action(Type.DISCARD, -1);
        }

        public static Action keep(int cardIndex) {
            return new Action(Type.KEEP, cardIndex);
        }

        public static Action flip(int cardIndex) {
            return new Action(Type.FLIP, cardIndex);
        }

        @Override
        public String toString() {
            return cardIndex < 0 ? type.toString() : type + "(" + cardIndex + ")";
        }
    }

    /** Fun opponent names, in the spirit of the original game's casual play. */
    public static final String[] NAMES = {
            "Frank", "Carl", "Lisa", "Anne", "Doris", "Mabel", "Gus", "Hank",
            "Rita", "Otto", "Pearl", "Stan", "Vera", "Walt", "Betty", "Norm",
            "Flo", "Irv", "Edna", "Bob", "Sue", "Moe", "Gina", "Lou", "Ted",
            "Marge", "Sam", "Nina", "Hal", "Ruth", "Earl", "Joan", "Roy",
            "Faye", "Leo", "June", "Abe", "Wanda", "Clyde", "Hilda", "Rex",
            "Opal", "Dale", "Gloria"
    };

    private static final int CARDS = Constants.NUMBER_OF_CARDS;
    private static final int COLUMNS = CARDS / 2;
    private static final int DECK_SIZE = 52;

    /** Expected scoring value of an unknown card (A=1..Q=12, K=0). */
    private static final double AVG_HIDDEN = 6.0;
    /** Reward for turning a face-down card face up (information / a new chance to pair). */
    private static final double UNCOVER_BONUS = 1.0;
    /** Taking the discard is only attractive when it improves the hand at least this much. */
    private static final double TAKE_DISCARD_THRESHOLD = -3.5;
    /** Cost of handing the opponent an immediate pair opportunity. */
    private static final double DANGER_WEIGHT = 3.0;
    /** After this many turns stuck with one face-down card, stop delaying the end. */
    private static final int STALL_TURNS_BEFORE_FORCE = 4;

    private final IdentityHashMap<Card, Boolean> seen = new IdentityHashMap<>();
    private final int[] seenCount = new int[14];

    private int previousHidden = -1;
    private int stalledTurns = 0;

    /** Picks a random display name for a new CPU opponent. */
    public static String randomName(Random random) {
        return NAMES[random.nextInt(NAMES.length)];
    }

    /**
     * Forgets everything that is no longer visible. Called when the discard pile is
     * reshuffled into the draw pile: burned cards become unknown again.
     */
    public void resetMemory() {
        seen.clear();
        Arrays.fill(seenCount, 0);
    }

    /** Fresh deal: forget the previous round's cards and endgame stall counter. */
    public void resetForNewRound() {
        resetMemory();
        previousHidden = -1;
        stalledTurns = 0;
    }

    /**
     * Looks at the current game and picks the next action for {@code me}. The caller applies
     * the action and calls this again, so a turn naturally takes two actions (for example
     * DRAW then KEEP).
     *
     * @param game      the live game
     * @param me        this CPU's player number
     * @param scoreCard cumulative match scores (may be null in unit tests)
     */
    public Action decide(GolfGame game, int me, ScoreCard scoreCard) {
        State state = game.getState();
        observeVisible(game);

        Hand myHand = state.getPlayerHands()[me];
        Hand opponentHand = state.getPlayerHands()[1 - me];
        int hidden = hiddenCount(myHand);

        switch (game.getGameState()) {
            case Waiting_for_draw_selection:
                updateStall(hidden);
                return decidePileChoice(state, me, hidden, scoreCard);
            case Draw_card_selected:
                return decideKeepOrReject(state, me, hidden, scoreCard);
            case Discard_card_selected:
                return decidePlacement(state, me, hidden, scoreCard);
            case Draw_card_discarded:
                return decideFlip(myHand);
            case Game_Over:
            default:
                return Action.draw(); // caller should never ask; harmless fallback
        }
    }

    // ------------------------------------------------------------------
    // Turn decisions
    // ------------------------------------------------------------------

    private Action decidePileChoice(State state, int me, int hidden, ScoreCard scoreCard) {
        // Draw a card so the next decision can reject it cleanly if we have stalled too long.
        if (forceEnd(hidden)) {
            return Action.draw();
        }
        Card top = state.getDiscardPile().peek();
        if (top == null || !top.isFaceUp) {
            // The discard top is face-up by rule; if it somehow is not, do not peek.
            return Action.draw();
        }
        double bias = endBias(state, me, hidden, scoreCard);
        Placement placement = bestPlacement(state, me, top.value, hidden, bias);
        return placement.utility <= TAKE_DISCARD_THRESHOLD ? Action.discard() : Action.draw();
    }

    private Action decideKeepOrReject(State state, int me, int hidden, ScoreCard scoreCard) {
        if (forceEnd(hidden)) {
            return Action.discard(); // reject, then flip the last face-down card
        }
        Card drawn = state.getDrawPile().peek();
        if (drawn == null || !drawn.isFaceUp) {
            // The drawn card is revealed by rule; if it somehow is not, do not peek.
            return Action.discard();
        }
        double bias = endBias(state, me, hidden, scoreCard);
        Placement placement = bestPlacement(state, me, drawn.value, hidden, bias);
        if (hidden == 0) {
            // Defensive: there is no face-down card to flip, so never reject.
            return Action.keep(placement.slot);
        }

        // Rejecting keeps the hand and uncovers one card. It also ends the round when
        // that was the last face-down card, which is good or bad depending on the score.
        double rejectUtility = -UNCOVER_BONUS;
        if (hidden == 1) {
            rejectUtility -= bias;
        }
        return placement.utility < rejectUtility ? Action.keep(placement.slot) : Action.discard();
    }

    private Action decidePlacement(State state, int me, int hidden, ScoreCard scoreCard) {
        if (forceEnd(hidden) && hidden == 1) {
            return Action.keep(firstHidden(state.getPlayerHands()[me]));
        }
        Card top = state.getDiscardPile().peek();
        if (top == null || !top.isFaceUp) {
            // Defensive: never evaluate a card whose value is not visible.
            return Action.keep(firstHidden(state.getPlayerHands()[me]));
        }
        double bias = endBias(state, me, hidden, scoreCard);
        Placement placement = bestPlacement(state, me, top.value, hidden, bias);
        return Action.keep(placement.slot);
    }

    private Action decideFlip(Hand myHand) {
        int bestIndex = -1;
        double bestPotential = -1.0;
        for (int i = 0; i < CARDS; i++) {
            Card card = myHand.getCard(i);
            if (card.isFaceUp) {
                continue;
            }
            int partnerIndex = i < COLUMNS ? i + COLUMNS : i - COLUMNS;
            Card partner = myHand.getCard(partnerIndex);
            double potential;
            if (partner.isFaceUp) {
                // Expected score saved if the hidden card matches its visible partner.
                double chance = matchChance(partner.value);
                double pair = pairScore(partner.value, partner.value);
                double miss = partner.score() + AVG_HIDDEN;
                potential = chance * (miss - pair);
            } else {
                // Both hidden: no immediate pair can be completed, but revealing one
                // still unlocks information for later turns.
                potential = 0.0;
            }
            if (potential > bestPotential) {
                bestPotential = potential;
                bestIndex = i;
            }
        }
        return bestIndex >= 0 ? Action.flip(bestIndex) : Action.flip(firstHidden(myHand));
    }

    // ------------------------------------------------------------------
    // Placement evaluation
    // ------------------------------------------------------------------

    private static final class Placement {
        final int slot;
        final double delta;
        final double utility;

        Placement(int slot, double delta, double utility) {
            this.slot = slot;
            this.delta = delta;
            this.utility = utility;
        }
    }

    /**
     * Finds the best slot for {@code value}, or null if the hand is empty (never in a real
     * game). Lower utility is better. Utility is the estimated column-score change plus
     * bonuses/penalties for uncovering, ending the round, and feeding the opponent.
     */
    private Placement bestPlacement(State state, int me, int value, int hidden, double endBias) {
        Hand hand = state.getPlayerHands()[me];
        Hand opponent = state.getPlayerHands()[1 - me];
        Placement best = null;

        for (int slot = 0; slot < CARDS; slot++) {
            int column = slot % COLUMNS;
            double before = columnValue(hand, column);
            double after = columnValueWithIncoming(hand, slot, value);
            double delta = after - before;

            Card oldCard = hand.getCard(slot);
            boolean replacesHidden = !oldCard.isFaceUp;

            double utility = delta;
            if (replacesHidden) {
                utility -= UNCOVER_BONUS;
            }
            if (replacesHidden && hidden == 1) {
                // This placement would end the round.
                utility -= endBias;
            }
            if (!replacesHidden) {
                // The replaced card becomes the discard top; the opponent may take it.
                utility += discardDanger(opponent, oldCard.value);
            }

            if (best == null || utility < best.utility - 1e-9
                    || (Math.abs(utility - best.utility) <= 1e-9 && delta < best.delta - 1e-9)) {
                best = new Placement(slot, delta, utility);
            }
        }
        return best;
    }

    /** The column score before the move, using expected values for hidden cards. */
    private double columnValue(Hand hand, int column) {
        return columnValue(hand.getCard(column), hand.getCard(column + COLUMNS));
    }

    private double columnValue(Card a, Card b) {
        if (a.isFaceUp && b.isFaceUp) {
            return pairScore(a.value, b.value);
        }
        if (!a.isFaceUp && !b.isFaceUp) {
            return 2.0 * AVG_HIDDEN;
        }
        Card up = a.isFaceUp ? a : b;
        double chance = matchChance(up.value);
        double pair = pairScore(up.value, up.value);
        double miss = up.score() + AVG_HIDDEN;
        return chance * pair + (1.0 - chance) * miss;
    }

    /** The affected column's value if a face-up {@code value} replaces the card at {@code slot}. */
    private double columnValueWithIncoming(Hand hand, int slot, int value) {
        int partnerIndex = slot < COLUMNS ? slot + COLUMNS : slot - COLUMNS;
        Card partner = hand.getCard(partnerIndex);
        if (partner.isFaceUp) {
            return pairScore(value, partner.value);
        }
        double chance = matchChance(value);
        double pair = pairScore(value, value);
        double miss = score(value) + AVG_HIDDEN;
        return chance * pair + (1.0 - chance) * miss;
    }

    /**
     * How much immediate pair value the opponent would gain from seeing {@code value} on
     * the discard pile. A face-up card of that rank can take it directly into its column.
     */
    private double discardDanger(Hand opponent, int value) {
        double danger = 0.0;
        for (int column = 0; column < COLUMNS; column++) {
            Card a = opponent.getCard(column);
            Card b = opponent.getCard(column + COLUMNS);
            boolean aMatches = a.isFaceUp && a.value == value;
            boolean bMatches = b.isFaceUp && b.value == value;
            // Already-paired columns gain nothing from another copy.
            if (aMatches && bMatches) {
                continue;
            }
            if (aMatches || bMatches) {
                danger += 1.0;
            }
        }
        return danger * DANGER_WEIGHT;
    }

    // ------------------------------------------------------------------
    // Score / endgame helpers
    // ------------------------------------------------------------------

    private double endBias(State state, int me, int hidden, ScoreCard scoreCard) {
        if (hidden != 1) {
            return 0.0; // ending is not a one-move decision until only one card remains
        }
        Hand myHand = state.getPlayerHands()[me];
        Hand opponent = state.getPlayerHands()[1 - me];

        int myTotal = scoreCard == null ? 0 : scoreCard.getTotal(me);
        int opponentTotal = scoreCard == null ? 0 : scoreCard.getTotal(1 - me);
        double myEstimate = myTotal + estimateHand(myHand);
        double opponentEstimate = opponentTotal + estimateHand(opponent);
        double lead = opponentEstimate - myEstimate; // positive: CPU is ahead

        double bias = Math.max(-8.0, Math.min(8.0, lead / 8.0));
        if (stalledTurns >= STALL_TURNS_BEFORE_FORCE - 1) {
            bias = Math.max(bias, 4.0); // stop delaying; the round has gone on long enough
        }
        return bias;
    }

    private double estimateHand(Hand hand) {
        double total = 0.0;
        for (int column = 0; column < COLUMNS; column++) {
            total += columnValue(hand, column);
        }
        return total;
    }

    private void updateStall(int hidden) {
        if (hidden == 1) {
            if (previousHidden == 1) {
                stalledTurns++;
            } else {
                stalledTurns = 0;
            }
        } else {
            stalledTurns = 0;
        }
        previousHidden = hidden;
    }

    private boolean forceEnd(int hidden) {
        return hidden == 1 && stalledTurns >= STALL_TURNS_BEFORE_FORCE;
    }

    // ------------------------------------------------------------------
    // Counting / small helpers
    // ------------------------------------------------------------------

    /**
     * Records any cards currently visible on the table (face-up hand cards, the top of
     * the discard pile, and the drawn card while it is face up for consideration).
     */
    public void observeVisible(GolfGame game) {
        if (game == null) {
            return;
        }
        State state = game.getState();
        for (Hand hand : state.getPlayerHands()) {
            for (int i = 0; i < CARDS; i++) {
                Card card = hand.getCard(i);
                if (card.isFaceUp) {
                    markSeen(card);
                }
            }
        }
        Card discardTop = state.getDiscardPile().peek();
        if (discardTop != null && discardTop.isFaceUp) {
            markSeen(discardTop);
        }
        if (game.getGameState() == GameState.Draw_card_selected) {
            // The drawn card is face up while the player decides whether to keep it.
            Card drawn = state.getDrawPile().peek();
            if (drawn != null && drawn.isFaceUp) {
                markSeen(drawn);
            }
        }
    }

    private void markSeen(Card card) {
        if (seen.containsKey(card)) {
            return;
        }
        seen.put(card, Boolean.TRUE);
        if (card.value >= 0 && card.value < seenCount.length) {
            seenCount[card.value]++;
        }
    }

    private int remainingCopies(int value) {
        if (value < 0 || value >= seenCount.length) {
            return 0;
        }
        return Math.max(0, 4 - seenCount[value]);
    }

    /** Probability that one specific unseen card has the given rank. */
    private double matchChance(int value) {
        int unseen = DECK_SIZE - seen.size();
        if (unseen <= 0) {
            return 0.0;
        }
        double chance = remainingCopies(value) / (double) unseen;
        return Math.max(0.0, Math.min(1.0, chance));
    }

    private static int hiddenCount(Hand hand) {
        int count = 0;
        for (int i = 0; i < CARDS; i++) {
            if (!hand.getCard(i).isFaceUp) {
                count++;
            }
        }
        return count;
    }

    private static int firstHidden(Hand hand) {
        for (int i = 0; i < CARDS; i++) {
            if (!hand.getCard(i).isFaceUp) {
                return i;
            }
        }
        return 0;
    }

    private static double pairScore(int valueA, int valueB) {
        if (valueA != valueB) {
            return score(valueA) + score(valueB);
        }
        return valueA == 13 ? -2.0 : 0.0;
    }

    private static int score(int value) {
        return value == 13 ? 0 : value;
    }

    /** Exposed for tests: how many copies of a rank remain unseen. */
    int remainingCopiesForTest(int value) {
        return remainingCopies(value);
    }
}
