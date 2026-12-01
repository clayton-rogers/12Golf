package ca.claytonrogers.golf12.net;

import android.os.Handler;
import android.os.Looper;

import java.util.Random;

import ca.claytonrogers.golf12.logic.Constants;
import ca.claytonrogers.golf12.logic.CpuPlayer;
import ca.claytonrogers.golf12.logic.Deck;
import ca.claytonrogers.golf12.logic.GameState;
import ca.claytonrogers.golf12.logic.GolfGame;
import ca.claytonrogers.golf12.logic.Hand;
import ca.claytonrogers.golf12.logic.ScoreCard;
import ca.claytonrogers.golf12.logic.State;

/**
 * An offline two-player game: the human is player 0 and a {@link CpuPlayer} is player 1.
 * <p>
 * This is the single-player counterpart to {@link GameRoom}. It owns the same game objects
 * and emits the same {@link RoomSnapshot} contract, so the UI does not need a second code
 * path. Nothing here touches Firebase, so a match works with no network at all.
 * <p>
 * The CPU acts through a main-thread {@link Handler} with a short delay before every
 * individual action, which makes its turns easy for the human to follow. Between rounds the
 * CPU is always ready; pressing "Next Round" deals immediately.
 */
public final class LocalGame implements GameSession {

    public static final int HUMAN = 0;
    public static final int CPU = 1;

    /** Delay before each individual CPU action (draw, keep/reject, flip). */
    private static final long CPU_ACTION_DELAY_MS = 600L;

    private final GameRoom.Listener listener;
    private final String humanName;
    private final String cpuName;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final CpuPlayer cpuBrain = new CpuPlayer();

    private State state;
    private GolfGame game;
    private ScoreCard scoreCard;
    private int round;
    private int lastDrawPileSize;
    private boolean scoresAdded;
    private boolean humanReady;
    private boolean cpuReady;
    private boolean left;
    private boolean paused;
    private boolean started;
    private final Runnable cpuTick = this::runCpuAction;

    public LocalGame(String humanName, GameRoom.Listener listener) {
        this.humanName = humanName == null || humanName.trim().isEmpty()
                ? "You"
                : humanName.trim();
        this.cpuName = CpuPlayer.randomName(random) + " (CPU)";
        this.listener = listener;
    }

    public String cpuName() {
        return cpuName;
    }

    /** Deals the first round and starts the match. Safe to call once. */
    public void start() {
        if (started || left) {
            return;
        }
        started = true;
        scoreCard = new ScoreCard(2);
        round = 0;
        startNewRound();
        notifyListeners();
        maybeScheduleCpu();
    }

    // ------------------------------------------------------------------
    // Human actions
    // ------------------------------------------------------------------

    @Override
    public void chooseDrawPile() {
        if (!canHumanAct() || game.getGameState() != GameState.Waiting_for_draw_selection) {
            return;
        }
        game.chooseDrawPile();
        afterAction();
    }

    @Override
    public void chooseDiscardPile() {
        if (!canHumanAct()) {
            return;
        }
        GameState state = game.getGameState();
        if (!state.canChooseDiscardPile()) {
            return;
        }
        game.chooseDiscardPile();
        afterAction();
    }

    @Override
    public void chooseHandCard(int cardIndex) {
        if (!canHumanAct() || cardIndex < 0 || cardIndex >= Constants.NUMBER_OF_CARDS) {
            return;
        }
        GameState state = game.getGameState();
        if (!state.canChooseHandCard()) {
            return;
        }
        if (state == GameState.Draw_card_discarded
                && game.getState().getPlayerHands()[HUMAN].getCard(cardIndex).isFaceUp) {
            return;
        }
        game.chooseHandCard(cardIndex);
        afterAction();
    }

    @Override
    public void setReady(boolean ready) {
        if (left || game == null || !game.isGameOver()) {
            return;
        }
        if (!ready) {
            humanReady = false;
            notifyListeners();
            return;
        }
        humanReady = true;
        cpuReady = true;
        if (round < Constants.NUMBER_OF_ROUNDS) {
            startNewRound();
            notifyListeners();
            maybeScheduleCpu();
        } else {
            notifyListeners();
        }
    }

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    @Override
    public void pause() {
        paused = true;
        handler.removeCallbacks(cpuTick);
    }

    @Override
    public void resume() {
        if (left) {
            return;
        }
        paused = false;
        maybeScheduleCpu();
    }

    @Override
    public void leave() {
        if (left) {
            return;
        }
        left = true;
        handler.removeCallbacks(cpuTick);
    }

    // ------------------------------------------------------------------
    // CPU turn
    // ------------------------------------------------------------------

    private void maybeScheduleCpu() {
        if (left || paused || game == null || game.isGameOver()) {
            return;
        }
        if (game.getPlayerTurn() == CPU) {
            handler.removeCallbacks(cpuTick);
            handler.postDelayed(cpuTick, CPU_ACTION_DELAY_MS);
        }
    }

    private void runCpuAction() {
        if (left || paused || game == null || game.isGameOver()
                || game.getPlayerTurn() != CPU) {
            return;
        }
        CpuPlayer.Action action = cpuBrain.decide(game, CPU, scoreCard);
        applyCpuAction(action);
        afterAction();
    }

    private void applyCpuAction(CpuPlayer.Action action) {
        GameState current = game.getGameState();
        switch (action.type) {
            case DRAW:
                if (current == GameState.Waiting_for_draw_selection) {
                    game.chooseDrawPile();
                    return;
                }
                break;
            case DISCARD:
                if (current.canChooseDiscardPile()) {
                    game.chooseDiscardPile();
                    return;
                }
                break;
            case KEEP:
                if (current.canChooseHandCard() && isValidIndex(action.cardIndex)) {
                    game.chooseHandCard(action.cardIndex);
                    return;
                }
                break;
            case FLIP:
                if (current == GameState.Draw_card_discarded
                        && isValidIndex(action.cardIndex)
                        && !game.getState().getPlayerHands()[CPU]
                                .getCard(action.cardIndex).isFaceUp) {
                    game.chooseHandCard(action.cardIndex);
                    return;
                }
                break;
        }
        applyFallbackCpuAction(current);
    }

    /**
     * A defensive fallback so a bug in the heuristics can never deadlock a local match.
     * The normal path never needs this.
     */
    private void applyFallbackCpuAction(GameState current) {
        Hand cpuHand = game.getState().getPlayerHands()[CPU];
        switch (current) {
            case Waiting_for_draw_selection:
                game.chooseDrawPile();
                break;
            case Draw_card_selected:
                game.chooseDiscardPile(); // reject the drawn card
                break;
            case Discard_card_selected:
                game.chooseHandCard(firstHidden(cpuHand));
                break;
            case Draw_card_discarded:
                game.chooseHandCard(firstHidden(cpuHand));
                break;
            default:
                break;
        }
    }

    private static int firstHidden(Hand hand) {
        for (int i = 0; i < Constants.NUMBER_OF_CARDS; i++) {
            if (!hand.getCard(i).isFaceUp) {
                return i;
            }
        }
        return 0;
    }

    private static boolean isValidIndex(int index) {
        return index >= 0 && index < Constants.NUMBER_OF_CARDS;
    }

    // ------------------------------------------------------------------
    // Round / snapshot plumbing
    // ------------------------------------------------------------------

    private boolean canHumanAct() {
        return !left && game != null && !game.isGameOver()
                && game.getPlayerTurn() == HUMAN;
    }

    private void startNewRound() {
        round++;
        state = new State(2, random);
        game = new GolfGame(state, random);
        cpuBrain.resetForNewRound();
        cpuBrain.observeVisible(game);
        lastDrawPileSize = state.getDrawPile().size();
        scoresAdded = false;
        humanReady = false;
        cpuReady = false;
    }

    private void afterAction() {
        detectReshuffle();
        cpuBrain.observeVisible(game);
        if (game != null && game.isGameOver() && !scoresAdded) {
            scoreCard.add(game.getScores());
            scoresAdded = true;
            cpuReady = true; // the CPU is always ready to move on
        }
        notifyListeners();
        maybeScheduleCpu();
    }

    /** A reshuffle is the only thing that makes the draw pile grow. */
    private void detectReshuffle() {
        int size = state.getDrawPile().size();
        if (size > lastDrawPileSize) {
            cpuBrain.resetMemory();
        }
        lastDrawPileSize = size;
    }

    private void notifyListeners() {
        listener.onSnapshot(buildSnapshot());
    }

    private RoomSnapshot buildSnapshot() {
        Hand myHand = state.getPlayerHands()[HUMAN];
        Hand opponentHand = state.getPlayerHands()[CPU];
        Deck drawPile = state.getDrawPile();
        Deck discardPile = state.getDiscardPile();
        boolean gameOver = game.isGameOver();
        int[] roundScores = gameOver ? game.getScores() : null;
        GameState gameState = game.getGameState();
        boolean myTurn = game.getPlayerTurn() == HUMAN;

        return new RoomSnapshot(
                null,
                HUMAN,
                humanName,
                cpuName,
                true,
                true,
                round,
                myTurn,
                gameState,
                gameOver,
                roundScores,
                scoreCard,
                myHand,
                opponentHand,
                drawPile,
                discardPile,
                humanReady,
                cpuReady,
                false,
                false,
                true);
    }
}
