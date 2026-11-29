package ca.claytonrogers.golf12

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ca.claytonrogers.golf12.logic.Card
import ca.claytonrogers.golf12.ui.AppController
import ca.claytonrogers.golf12.ui.UiState

/**
 * Hosts the root composable of the application.
 *
 * Compose composables must be written in Kotlin — the Compose compiler is a
 * Kotlin plugin and does not process Java sources — so this is the single
 * Kotlin file in the project. All game state and behavior lives in Java
 * ([ui.AppController] / [ui.UiState]); this file only renders and forwards
 * user actions.
 */
object ComposeGlue {

    private val CardBack = Color(0xFF3F51B5)
    private val CardBorder = Color(0xFF263238)
    private val Red = Color.Red

    @Composable
    @JvmStatic
    fun App(controller: AppController) {
        MaterialTheme {
            Surface(modifier = Modifier.fillMaxSize()) {
                ObserveUiState(controller.uiState()) { state ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (state.connectionLost) {
                                ConnectionBanner()
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                if (state.showHowToPlay) {
                                    HowToPlayScreen(controller)
                                } else {
                                    when (state.screen) {
                                        UiState.Screen.ROOM -> RoomScreen(state, controller)
                                        UiState.Screen.GAME -> GameScreen(state, controller)
                                        UiState.Screen.SCORE -> ScoreScreen(state, controller)
                                    }
                                }
                            }
                        }
                        if (state.opponentLeft) {
                            OpponentLeftOverlay(controller)
                        }
                    }
                }
            }
        }
    }

    /** A red strip shown across the top when the room listener is cancelled. */
    @Composable
    private fun ConnectionBanner() {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFFB71C1C)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Connection issue — reconnecting…",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 6.dp)
            )
        }
    }

    /** A dimmed overlay offering to leave when the opponent has left the room. */
    @Composable
    private fun OpponentLeftOverlay(controller: AppController) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC000000)),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(24.dp)
            ) {
                Text("Opponent left the room", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { controller.leaveRoom() }) { Text("Back to menu") }
            }
        }
    }

    /**
     * Bridges the Java [UiState] into Compose: watches [UiState.version] and
     * re-composes [content] whenever it changes. The listener is registered for
     * the lifetime of the composition and always fires on the main thread.
     */
    @Composable
    private fun ObserveUiState(state: UiState, content: @Composable (UiState) -> Unit) {
        val version = remember { mutableIntStateOf(state.version) }
        DisposableEffect(state) {
            val listener = UiState.ChangeListener { version.intValue = state.version }
            state.addChangeListener(listener)
            onDispose { state.removeChangeListener(listener) }
        }
        version.intValue // read to register the composition dependency
        content(state)
    }

    // ------------------------------------------------------------------
    // Room screen (create / join)
    // ------------------------------------------------------------------

    @Composable
    private fun RoomScreen(state: UiState, controller: AppController) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("12 Golf", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(16.dp))

            if (state.inRoom) {
                Text("Room ${state.activeRoomCode}", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text("Your name: ${state.myName}")
                if (state.opponentJoined) {
                    Text("Opponent joined: ${state.opponentName()}")
                } else {
                    Text("Waiting for opponent to join…")
                }
                Spacer(Modifier.height(16.dp))
                Button(onClick = { controller.leaveRoom() }) { Text("Leave") }
            } else {
                OutlinedTextField(
                    value = state.myName,
                    onValueChange = { controller.setMyName(it) },
                    label = { Text("Your name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { controller.createRoom() },
                    enabled = state.myName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Create room")
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.joinCode,
                    onValueChange = { controller.setJoinCode(it) },
                    label = { Text("Room code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = { controller.joinRoom() },
                    enabled = state.joinCode.isNotBlank() && state.myName.isNotBlank() && !state.joining,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (state.joining) "Joining…" else "Join room")
                }
                if (state.roomError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(state.roomError, color = MaterialTheme.colorScheme.error)
                }
            }

            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { controller.showHowToPlay() }) { Text("How to play") }
        }
    }

    // ------------------------------------------------------------------
    // How-to-Play (rules) screen
    // ------------------------------------------------------------------

    @Composable
    private fun HowToPlayScreen(controller: AppController) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text("How to Play", style = MaterialTheme.typography.headlineMedium)

            RuleSection("The Goal") {
                Text("A match is 10 rounds. In each round you try to score as few points as possible. After 10 rounds, the player with the lowest total score wins.")
            }

            RuleSection("Setting Up") {
                Text("• Each player is dealt 12 cards, all face down, laid out in 6 columns of 2.")
                Text("• One face-down card starts the discard pile. The remaining 27 cards form the draw pile.")
                Text("• A random player goes first.")
            }

            RuleSection("Your Turn") {
                Text("On your turn, do exactly one of these three things:")
                Text("1.  Draw — take the top card of the draw pile into your hand (it goes in face up), then put any one card from your hand on the discard pile.")
                Text("2.  Discard — take the top card of the discard pile into your hand (it goes in face up), then put any one card from your hand on the discard pile.")
                Text("3.  Draw and discard — take the top card of the draw pile and put it straight onto the discard pile (it does not go into your hand), then flip one face-down card in your hand face up.")
            }

            RuleSection("Ending a Round") {
                Text("The moment all 12 of your cards are face up, you are done for the round. Your opponent gets one more turn, then the round ends and any remaining face-down cards are revealed.")
            }

            RuleSection("Scoring") {
                Text("• Cards are worth their face value: A = 1, 2–10 = their number, J = 11, Q = 12, K = 0.")
                Text("• Pairs: two cards of the same rank in the same column (top and bottom) cancel each other out — together they are worth 0.")
                Text("• Exception: a pair of kings is worth −2.")
            }

            RuleSection("When the Draw Pile Runs Out") {
                Text("The discard pile — every card except its top card — is shuffled and becomes the new draw pile.")
            }

            Button(
                onClick = { controller.hideHowToPlay() },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Back")
            }
        }
    }

    /** A titled block of rule text, styled like a card game's instruction leaflet. */
    @Composable
    private fun RuleSection(title: String, content: @Composable () -> Unit) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }

    // ------------------------------------------------------------------
    // Game screen
    // ------------------------------------------------------------------

    @Composable
    private fun GameScreen(state: UiState, controller: AppController) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: room code + round + leave
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Room ${state.activeRoomCode}", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text("Round ${state.round}/${state.maxRounds}", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { controller.leaveRoom() }) { Text("Leave") }
            }

            // Players + live scores (revealed cards only, as in the original)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(state.player0Name ?: "Player 0", style = MaterialTheme.typography.bodyLarge)
                    Text("Score: ${state.player0Score}", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.weight(1f))
                Column {
                    Text(state.player1Name ?: "Player 1", style = MaterialTheme.typography.bodyLarge)
                    Text("Score: ${state.player1Score}", style = MaterialTheme.typography.bodySmall)
                }
            }

            // Prompt / turn
            Text(
                text = (if (state.myTurn) "Your turn — " else "Opponent's turn — ") + state.gamePrompt,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            // Piles
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                state.drawPile?.let { draw ->
                    CardView(
                        card = draw.peek(),
                        enabled = state.canAct,
                        onClick = { controller.chooseDrawPile() }
                    )
                }
                Spacer(Modifier.width(20.dp))
                state.discardPile?.let { discard ->
                    CardView(
                        card = discard.peek(),
                        enabled = state.canAct,
                        onClick = { controller.chooseDiscardPile() }
                    )
                }
            }

            // Hand: 2 rows of 6 (cards i and i+6 form a column pair)
            val hand = state.myHand
            for (row in 0..1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (col in 0..5) {
                        val idx = row * 6 + col
                        hand?.let { h ->
                            CardView(
                                card = h.getCard(idx),
                                enabled = state.canAct,
                                onClick = { controller.chooseHandCard(idx) }
                            )
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Score screen
    // ------------------------------------------------------------------

    @Composable
    private fun ScoreScreen(state: UiState, controller: AppController) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Round ${state.round} over", style = MaterialTheme.typography.headlineSmall)

            // This round's score
            val roundScores = state.roundScores
            if (roundScores != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(state.player0Name ?: "P0", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.weight(1f))
                    Text("${roundScores[0]}  –  ${roundScores[1]}", style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.weight(1f))
                    Text(state.player1Name ?: "P1", style = MaterialTheme.typography.bodyLarge)
                }
            }

            // Score table (all completed rounds, including this one)
            val scoreCard = state.scoreCard
            if (scoreCard != null) {
                Row {
                    Text("Round", modifier = Modifier.width(70.dp))
                    Text(state.player0Name ?: "P0", modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    Text(state.player1Name ?: "P1", modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                }
                for (r in 0 until scoreCard.getNumberOfRoundsPlayed()) {
                    Row {
                        Text("${r + 1}", modifier = Modifier.width(70.dp))
                        Text(scoreCard.getScore(r, 0).toString(), modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                        Text(scoreCard.getScore(r, 1).toString(), modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
                    }
                }
                Row {
                    Text("Total", modifier = Modifier.width(70.dp), style = MaterialTheme.typography.titleSmall)
                    Text(scoreCard.getTotal(0).toString(), modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
                    Text(scoreCard.getTotal(1).toString(), modifier = Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
                }
            }

            Spacer(Modifier.weight(1f))

            // Ready status
            if (state.myReady || state.opponentReady) {
                Text(
                    text = when {
                        state.myReady && state.opponentReady -> "Both ready — dealing…"
                        state.myReady -> "Waiting for opponent…"
                        else -> "Opponent is ready…"
                    },
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Advance button: "Next Round" (rounds 1–9) or "Finish" (round 10).
            if (state.round >= state.maxRounds) {
                Button(
                    onClick = { controller.leaveRoom() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Finish")
                }
            } else {
                Button(
                    onClick = { controller.setReady() },
                    enabled = !state.myReady,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Next Round")
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Card rendering
    // ------------------------------------------------------------------

    @Composable
    private fun CardView(card: Card?, enabled: Boolean, onClick: () -> Unit) {
        val c = card
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (c != null && c.isFaceUp) Color.White else CardBack)
                .border(width = 1.dp, color = CardBorder, shape = RoundedCornerShape(8.dp))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            if (c != null && c.isFaceUp) {
                val isRed = c.suit == Card.Suit.hearts || c.suit == Card.Suit.diamonds
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(c.faceValue(), style = MaterialTheme.typography.titleSmall, color = if (isRed) Red else Color.Black)
                    Text(c.suit.toString(), style = MaterialTheme.typography.titleSmall, color = if (isRed) Red else Color.Black)
                }
            } else {
                Text("✦", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
