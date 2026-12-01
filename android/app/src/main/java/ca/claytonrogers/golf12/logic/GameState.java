package ca.claytonrogers.golf12.logic;

/**
 * Represents what part of the game the game is in so that it knows what actions to expect next.
 * <p>
 * Ported from the original project's Common package, with action-legality helpers added
 * so the networking layer can avoid pushing moves the state machine would ignore.
 */
public enum GameState {
    Waiting_for_draw_selection,
    Draw_card_selected,
    Discard_card_selected,
    Draw_card_discarded,
    Game_Over;

    /**
     * Whether the discard pile may be chosen in this state: either to take its top
     * card into the hand ({@code Waiting_for_draw_selection}) or to put the drawn
     * card straight onto it ({@code Draw_card_selected}).
     */
    public boolean canChooseDiscardPile() {
        return this == Waiting_for_draw_selection || this == Draw_card_selected;
    }

    /**
     * Whether a hand card may be chosen in this state. In
     * {@code Draw_card_discarded} only a face-down card is legal; the caller is
     * responsible for that check.
     */
    public boolean canChooseHandCard() {
        return this == Draw_card_selected
                || this == Discard_card_selected
                || this == Draw_card_discarded;
    }

    @Override
    public String toString() {
        switch (this) {
            case Waiting_for_draw_selection:
                return "Select the draw or discard pile.";
            case Draw_card_discarded:
                return "Select a face-down card to flip.";
            case Discard_card_selected:
                return "Select one of your cards to replace.";
            case Draw_card_selected:
                return "Select the discard pile, or one of your cards to replace.";
            case Game_Over:
                return "Game Over.";
        }

        System.out.println("Could not find a string value for the enum: " + this.name());
        return "";
    }
}
