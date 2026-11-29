package ca.claytonrogers.golf12.net;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.UUID;

/**
 * A stable, per-install identifier used to recognise a returning player.
 * <p>
 * Display names are not unique, so a name cannot safely decide which player slot a
 * rejoin belongs to (a joiner typing the host's name would otherwise be treated as
 * the host). This id is generated once and kept in {@link SharedPreferences}.
 */
public final class ClientId {

    private static final String PREFS_NAME = "golf12_client";
    private static final String KEY_CLIENT_ID = "client_id";

    private ClientId() {
    }

    /** Returns this install's id, creating and persisting it on first use. */
    public static synchronized String get(Context context) {
        Context appContext = context.getApplicationContext();
        if (appContext == null) {
            appContext = context;
        }
        SharedPreferences prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String id = prefs.getString(KEY_CLIENT_ID, null);
        if (id == null) {
            id = UUID.randomUUID().toString();
            prefs.edit().putString(KEY_CLIENT_ID, id).apply();
        }
        return id;
    }
}
