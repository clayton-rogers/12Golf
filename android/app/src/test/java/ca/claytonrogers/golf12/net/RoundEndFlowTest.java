package ca.claytonrogers.golf12.net;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import ca.claytonrogers.golf12.logic.GameState;
import ca.claytonrogers.golf12.ui.AppController;
import ca.claytonrogers.golf12.ui.UiState;

/**
 * Verifies the round-end pause: a finished round stays on the final table layout
 * until the player presses Next, then a later snapshot for the next round returns
 * to the game screen.
 */
public class RoundEndFlowTest {

    private static RoomSnapshot snapshot(boolean gameOver, int round) {
        return new RoomSnapshot(
                "TEST",
                0,
                "P0",
                "P1",
                true,
                true,
                round,
                false,
                gameOver ? GameState.Game_Over : GameState.Waiting_for_draw_selection,
                gameOver,
                null,
                null,
                null,
                null,
                null,
                null,
                false,
                false,
                false,
                false,
                false);
    }

    @Test
    public void roundEndPausesOnFinalLayoutUntilNext() {
        AppController controller = new AppController(null);

        controller.onSnapshot(snapshot(true, 1));
        assertEquals(UiState.Screen.GAME, controller.uiState().screen);
        assertTrue(controller.uiState().roundOver);

        controller.showScores();
        assertEquals(UiState.Screen.SCORE, controller.uiState().screen);
        assertFalse(controller.uiState().roundOver);

        // Repeated game-over snapshots must not bounce back to the table.
        controller.onSnapshot(snapshot(true, 1));
        assertEquals(UiState.Screen.SCORE, controller.uiState().screen);
    }

    @Test
    public void nextDealReturnsToTheGame() {
        AppController controller = new AppController(null);

        controller.onSnapshot(snapshot(true, 1));
        assertTrue(controller.uiState().roundOver);

        // Acknowledge round 1, so only the reset on the next deal clears the flag.
        controller.showScores();
        assertEquals(UiState.Screen.SCORE, controller.uiState().screen);

        controller.onSnapshot(snapshot(false, 2));
        assertEquals(UiState.Screen.GAME, controller.uiState().screen);
        assertFalse(controller.uiState().roundOver);

        // The next round's end must pause on the table again: the acknowledgement
        // applies to one round, not to the rest of the session.
        controller.onSnapshot(snapshot(true, 2));
        assertEquals(UiState.Screen.GAME, controller.uiState().screen);
        assertTrue(controller.uiState().roundOver);
    }
}
