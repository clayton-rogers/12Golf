package ca.claytonrogers.golf12.logic;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for which actions are legal in each {@link GameState}.
 * <p>
 * These guard the networking layer's action gating: an action that the state
 * machine would ignore must not be pushed as a move.
 */
public class GameStateTest {

    @Test
    public void discardPileCanBeChosenFromWaitingOrAfterDraw() {
        assertTrue(GameState.Waiting_for_draw_selection.canChooseDiscardPile());
        assertTrue(GameState.Draw_card_selected.canChooseDiscardPile());
        assertFalse(GameState.Discard_card_selected.canChooseDiscardPile());
        assertFalse(GameState.Draw_card_discarded.canChooseDiscardPile());
        assertFalse(GameState.Game_Over.canChooseDiscardPile());
    }

    @Test
    public void handCardCanBeChosenOnlyAfterAPileIsChosen() {
        assertFalse(GameState.Waiting_for_draw_selection.canChooseHandCard());
        assertTrue(GameState.Draw_card_selected.canChooseHandCard());
        assertTrue(GameState.Discard_card_selected.canChooseHandCard());
        assertTrue(GameState.Draw_card_discarded.canChooseHandCard());
        assertFalse(GameState.Game_Over.canChooseHandCard());
    }
}
