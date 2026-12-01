package ca.claytonrogers.golf12

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.claytonrogers.golf12.logic.Card
import ca.claytonrogers.golf12.logic.GameState
import ca.claytonrogers.golf12.logic.Hand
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
    private val CardFace = Color(0xFFFCFCFA)
    private val CardBorder = Color(0xFF263238)
    private val CardInk = Color(0xFF1E1E1E)
    private val Red = Color(0xFFC62828)
    private val HandGap = 4.dp
    private const val CardAspect = 1.4f // height / width, roughly a real playing card

    @Composable
    @JvmStatic
    fun App(controller: AppController) {
        val darkTheme = isSystemInDarkTheme()
        MaterialTheme(colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()) {
            Surface(modifier = Modifier.fillMaxSize()) {
                ObserveUiState(controller.uiState()) { state ->
                    // The rules screen is a Compose overlay, so it needs to handle the
                    // system back gesture/button itself.
                    BackHandler(enabled = state.showHowToPlay) {
                        controller.hideHowToPlay()
                    }
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            if (state.connectionLost) {
                                ConnectionBanner()
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                if (state.showHowToPlay) {
                                    HowToPlayScreen(controller)
                                } else {
                                    when (state.screen ?: UiState.Screen.ROOM) {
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
        val context = LocalContext.current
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Room ${state.activeRoomCode}", style = MaterialTheme.typography.titleLarge)
                    state.activeRoomCode?.let { code ->
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { shareRoomCode(context, code) }) {
                            Text("Share")
                        }
                    }
                }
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
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { controller.playVsCpu() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Play vs CPU")
                }
                Text(
                    "Practice against the computer — no connection needed.",
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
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

    /** Hands the room code to whichever messaging/app the user picks. */
    private fun shareRoomCode(context: Context, code: String) {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "Join my 12Golf room! Room code: $code")
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share room code"))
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
                Text("• One face-up card starts the discard pile. The remaining 27 cards form the draw pile.")
                Text("• A random player goes first.")
            }

            RuleSection("Your Turn") {
                Text("On your turn, choose one of the two piles:")
                Text("1.  Discard — take the top card of the discard pile and put it face up in one of your 12 spots. The card that was in that spot goes onto the discard pile.")
                Text("2.  Draw — take the top card of the draw pile, face up, then decide:")
                Text("     •  Keep it — put it face up in one of your 12 spots. The card that was in that spot goes onto the discard pile.")
                Text("     •  Reject it — put it straight onto the discard pile, then turn one of your face-down cards face up.")
                Text("Either way, the card that goes onto the discard pile is always the one you just replaced.")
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
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            // Fit the 12-card hands on the narrowest common phones, and allow the
            // middle piles to be a little larger than the hand cards.
            val roundOver = state.roundOver
            val widthBudget = (maxWidth - HandGap * 5f) / 6f
            // Round-over adds a Next button below the piles.
            val heightBudget = (maxHeight - (if (roundOver) 250.dp else 210.dp)) / 7.42f
            val cardWidth = minOf(widthBudget, heightBudget, 56.dp).coerceAtLeast(32.dp)
            val pileWidth = minOf(cardWidth * 1.3f, 74.dp)

            val gameState = state.gameState
            val canChooseDraw = state.canAct && gameState == GameState.Waiting_for_draw_selection
            val canChooseDiscard = state.canAct && gameState != null && gameState.canChooseDiscardPile()
            val canChooseHand = state.canAct && gameState != null && gameState.canChooseHandCard()
            val myScore = if (state.myPlayerNumber == 0) state.player0Score else state.player1Score
            val opponentScore = if (state.myPlayerNumber == 0) state.player1Score else state.player0Score
            val myName = (state.myName ?: "").ifBlank { "You" }
            val opponentName = state.opponentName() ?: "Opponent"

            Column(modifier = Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (state.vsCpu) "Single Player"
                        else "Room ${state.activeRoomCode}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.weight(1f))
                    Text("Round ${state.round}/${state.maxRounds}", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { controller.leaveRoom() }) { Text("Leave") }
                }
                Spacer(Modifier.height(4.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    HandArea(
                        name = opponentName,
                        score = opponentScore,
                        hand = state.opponentHand,
                        cardWidth = cardWidth,
                        isTurn = !state.myTurn && !state.gameOver,
                        enabled = false,
                        canChoose = { false },
                        onCardClick = {}
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = when {
                                roundOver -> "Round over — review the table"
                                state.myTurn -> "Your turn — ${state.gamePrompt}"
                                else -> "$opponentName's turn"
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            PileColumn(
                                label = "Draw",
                                card = state.drawPile?.peek(),
                                count = state.drawPile?.size() ?: 0,
                                width = pileWidth,
                                faceUp = gameState == GameState.Draw_card_selected,
                                enabled = canChooseDraw,
                                kind = PileKind.DRAW,
                                onClick = { controller.chooseDrawPile() }
                            )
                            Spacer(Modifier.width(8.dp))
                            PileColumn(
                                label = "Discard",
                                card = state.discardPile?.peek(),
                                count = state.discardPile?.size() ?: 0,
                                width = pileWidth,
                                faceUp = true,
                                enabled = canChooseDiscard,
                                kind = PileKind.DISCARD,
                                onClick = { controller.chooseDiscardPile() }
                            )
                        }
                        if (roundOver) {
                            Spacer(Modifier.height(10.dp))
                            Button(onClick = { controller.showScores() }) {
                                Text("Next")
                            }
                        }
                    }

                    HandArea(
                        name = myName,
                        score = myScore,
                        hand = state.myHand,
                        cardWidth = cardWidth,
                        isTurn = state.myTurn && !state.gameOver,
                        enabled = canChooseHand,
                        canChoose = { card ->
                            canChooseHand &&
                                (gameState != GameState.Draw_card_discarded || card?.isFaceUp == false)
                        },
                        onCardClick = { controller.chooseHandCard(it) }
                    )
                }
            }
        }
    }

    @Composable
    private fun HandArea(
        name: String,
        score: Int,
        hand: Hand?,
        cardWidth: Dp,
        isTurn: Boolean,
        enabled: Boolean,
        canChoose: (Card?) -> Boolean,
        onCardClick: (Int) -> Unit
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (isTurn) FontWeight.Bold else FontWeight.Normal,
                    color = if (isTurn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.weight(1f))
                Text("Score: $score", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(4.dp))
            for (row in 0..1) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(HandGap, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (col in 0..5) {
                        val index = row * 6 + col
                        val card = hand?.getCard(index)
                        CardView(
                            card = card,
                            width = cardWidth,
                            enabled = enabled && canChoose(card),
                            onClick = { onCardClick(index) }
                        )
                    }
                }
                if (row == 0) Spacer(Modifier.height(HandGap))
            }
        }
    }

    @Composable
    private fun PileColumn(
        label: String,
        card: Card?,
        count: Int,
        width: Dp,
        faceUp: Boolean,
        enabled: Boolean,
        kind: PileKind,
        onClick: () -> Unit
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            PileCard(
                card = card,
                width = width,
                count = count,
                faceUp = faceUp,
                enabled = enabled,
                kind = kind,
                onClick = onClick
            )
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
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

    private enum class PileKind { DRAW, DISCARD }

    @Composable
    private fun CardView(card: Card?, width: Dp, enabled: Boolean, onClick: () -> Unit) {
        val c = card
        val faceUp = c != null && c.isFaceUp
        val cardHeight = width * CardAspect
        Box(
            modifier = Modifier
                .width(width)
                .height(cardHeight)
                .clip(RoundedCornerShape(6.dp))
                .background(if (faceUp) CardFace else CardBack)
                .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                .clickable(enabled = enabled, onClick = onClick)
                .semantics {
                    contentDescription = if (faceUp) {
                        "${c!!.faceValue()} of ${c.suit}"
                    } else {
                        "Face-down card"
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (faceUp) {
                CardFaceContent(c!!, width)
            } else {
                CardBackContent(width)
            }
        }
    }

    @Composable
    private fun PileCard(
        card: Card?,
        width: Dp,
        count: Int,
        faceUp: Boolean,
        enabled: Boolean,
        kind: PileKind,
        onClick: () -> Unit
    ) {
        val c = card
        val cardHeight = width * CardAspect
        val layers = if (count > 1) minOf(count, 3) else 1
        val offset = 3.dp
        val stackOffset = offset * (layers - 1).toFloat()
        // Room around the pile for the discard's outside corner brackets. The
        // draw marker is still drawn inside its top card, unchanged.
        val markerMargin = 10.dp
        val outerWidth = width + markerMargin * 2f + stackOffset
        val outerHeight = cardHeight + markerMargin * 2f + stackOffset

        Box(modifier = Modifier.width(outerWidth).height(outerHeight)) {
            for (i in (layers - 1) downTo 1) {
                Box(
                    modifier = Modifier
                        .offset(
                            x = markerMargin + offset * i.toFloat(),
                            y = markerMargin + offset * i.toFloat()
                        )
                        .width(width)
                        .height(cardHeight)
                        .clip(RoundedCornerShape(6.dp))
                        .background(CardBack)
                        .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                )
            }

            Box(
                modifier = Modifier
                    .offset(x = markerMargin, y = markerMargin)
                    .width(width)
                    .height(cardHeight)
                    .shadow(2.dp, RoundedCornerShape(6.dp))
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (c != null && faceUp) CardFace else CardBack)
                    .border(1.dp, CardBorder, RoundedCornerShape(6.dp))
                    .clickable(enabled = enabled, onClick = onClick)
                    .semantics {
                        contentDescription = if (c != null && faceUp) {
                            "${c.faceValue()} of ${c.suit}"
                        } else {
                            "Face-down card"
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (c != null && faceUp) {
                    CardFaceContent(c, width)
                } else {
                    CardBackContent(width)
                }
                if (kind == PileKind.DRAW) {
                    DrawPileMarker(
                        onFaceUpCard = c != null && faceUp,
                        modifier = Modifier.matchParentSize()
                    )
                }
            }

            if (kind == PileKind.DISCARD) {
                DiscardCorners(
                    color = if (c != null && faceUp) CardBorder else Color.White.copy(alpha = 0.9f),
                    cardLeft = markerMargin,
                    cardTop = markerMargin,
                    cardWidth = width,
                    cardHeight = cardHeight,
                    stackOffset = stackOffset,
                    modifier = Modifier.matchParentSize()
                )
            }
        }
    }

    @Composable
    private fun CardFaceContent(card: Card, width: Dp) {
        val isRed = card.suit == Card.Suit.hearts || card.suit == Card.Suit.diamonds
        val ink = if (isRed) Red else CardInk
        val valueSize = (width.value * 0.30f).coerceIn(11f, 20f).sp
        val suitSize = (width.value * 0.32f).coerceIn(12f, 22f).sp
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = card.faceValue(),
                color = ink,
                fontSize = valueSize,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = card.suit.toString(),
                color = ink,
                fontSize = suitSize,
                fontWeight = FontWeight.SemiBold
            )
        }
    }

    @Composable
    private fun CardBackContent(width: Dp) {
        Text(
            text = "✦",
            color = Color.White.copy(alpha = 0.9f),
            fontSize = (width.value * 0.36f).coerceIn(14f, 28f).sp
        )
    }

    /** A bold inset outline on the draw pile's top card. */
    @Composable
    private fun DrawPileMarker(onFaceUpCard: Boolean, modifier: Modifier = Modifier) {
        val markerColor = if (onFaceUpCard) CardBorder else Color.White.copy(alpha = 0.9f)
        Canvas(modifier = modifier) {
            val inset = 7.dp.toPx()
            val strokeWidth = 2.5.dp.toPx()
            val cornerRadius = 4.dp.toPx()
            drawRoundRect(
                color = markerColor,
                topLeft = Offset(inset, inset),
                size = Size(size.width - inset * 2, size.height - inset * 2),
                cornerRadius = CornerRadius(cornerRadius, cornerRadius),
                style = Stroke(width = strokeWidth)
            )
        }
    }

    /**
     * Four bold corner brackets drawn just outside the discard pile. The bracket
     * bounds include the pile's stack offset so the brackets frame the whole stack.
     */
    @Composable
    private fun DiscardCorners(
        color: Color,
        cardLeft: Dp,
        cardTop: Dp,
        cardWidth: Dp,
        cardHeight: Dp,
        stackOffset: Dp,
        modifier: Modifier = Modifier
    ) {
        Canvas(modifier = modifier) {
            val gap = 6.dp.toPx()
            val strokeWidth = 2.5.dp.toPx()
            val left = cardLeft.toPx() - gap
            val top = cardTop.toPx() - gap
            val right = cardLeft.toPx() + cardWidth.toPx() + stackOffset.toPx() + gap
            val bottom = cardTop.toPx() + cardHeight.toPx() + stackOffset.toPx() + gap
            val len = minOf(cardWidth.toPx(), cardHeight.toPx()) * 0.22f

            val radius = minOf(8.dp.toPx(), len / 2f)
            val path = Path().apply {
                // Top-left
                moveTo(left, top + len)
                lineTo(left, top + radius)
                quadraticBezierTo(left, top, left + radius, top)
                lineTo(left + len, top)

                // Top-right
                moveTo(right - len, top)
                lineTo(right - radius, top)
                quadraticBezierTo(right, top, right, top + radius)
                lineTo(right, top + len)

                // Bottom-left
                moveTo(left, bottom - len)
                lineTo(left, bottom - radius)
                quadraticBezierTo(left, bottom, left + radius, bottom)
                lineTo(left + len, bottom)

                // Bottom-right
                moveTo(right - len, bottom)
                lineTo(right - radius, bottom)
                quadraticBezierTo(right, bottom, right, bottom - radius)
                lineTo(right, bottom - len)
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = strokeWidth,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
        }
    }
}
