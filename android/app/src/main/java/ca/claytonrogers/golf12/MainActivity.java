package ca.claytonrogers.golf12;

import android.os.Bundle;

import androidx.activity.ComponentActivity;
import androidx.activity.compose.ComponentActivityKt;

import ca.claytonrogers.golf12.net.Firebase;
import ca.claytonrogers.golf12.net.GameRoom;
import ca.claytonrogers.golf12.ui.AppController;
import kotlin.Unit;

/**
 * The single activity of the application. It hosts the Compose UI.
 * <p>
 * It initializes Firebase, creates the {@link AppController} (which owns the
 * room and all UI state), and hands the controller to the root composable.
 * <p>
 * Compose composables must be written in Kotlin, so the root composable lives
 * in {@link ComposeGlue} (the only Kotlin file in the project). From Java the
 * Kotlin extension function {@code setContent} is called through its file
 * facade class {@link ComponentActivityKt}.
 */
public class MainActivity extends ComponentActivity {

    private AppController controller;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Initialize Firebase with the explicit database URL (no google-services plugin).
        Firebase.init(this);
        // Best-effort cleanup of stale empty rooms (RTDB has no TTL).
        GameRoom.pruneStaleRooms(this);
        // The controller owns the room + all UI state; the Kotlin root reads it.
        controller = new AppController(this);
        ComponentActivityKt.setContent(this, null, (composer, changed) -> {
            ComposeGlue.App(controller, composer, 0);
            return Unit.INSTANCE;
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        // Re-attach the room listener (and re-sync) when the app is foregrounded.
        controller.resume();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Detach the room listener while the app is backgrounded.
        controller.pause();
    }
}
