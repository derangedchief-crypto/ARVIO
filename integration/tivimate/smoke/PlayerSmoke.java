package com.arvio.tv.integration.smoke;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.*;
import java.util.concurrent.*;

/** Only installed in the disposable CI emulator; never packaged in the candidate. */
public final class PlayerSmoke extends Instrumentation {
    Activity host;
    public void onCreate(Bundle args) { super.onCreate(args); start(); }
    public void onStart() {
        Bundle result = new Bundle();
        try {
            host = startActivitySync(new Intent().setClassName("com.arvio.tv.integration",
                "ar.tvplayer.tv.ui.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            long end = SystemClock.elapsedRealtime() + 90000;
            boolean mounted = false;
            while (SystemClock.elapsedRealtime() < end) {
                final boolean[] found = {false};
                runOnMainSync(() -> {
                    ViewGroup decor = (ViewGroup) host.getWindow().getDecorView();
                    for (int i = 0; i < decor.getChildCount(); i++)
                        if (decor.getChildAt(i).getClass().getName().equals("androidx.compose.ui.platform.ComposeView"))
                            found[0] = true;
                });
                if (found[0]) { mounted = true; break; }
                SystemClock.sleep(250);
            }
            require(mounted, "Embedded activation did not mount");
            SystemClock.sleep(3000);
            screenshot("activation");
            Exception guideFailure = null;
            try {
                provision("fixture");
                awaitGuide();
                // Reproduce 457's missing guide without touching playlist/channels.
                removeGuideAssignments();
                provision("fixture"); // must not create a second playlist
                awaitGuide();
                provision("changed"); // must update the owned row, not add another
                awaitGuide();
                require(countPlaylists() == 1, "Duplicate activation playlists");
            } catch (Exception error) {
                guideFailure = error;
                android.util.Log.e("HUB_SMOKE", "Fixture EPG phase failed: " + error);
            }
            runOnMainSync(() -> host.finish());
            host = startActivitySync(new Intent().setClassName("com.arvio.tv.integration",
                "ar.tvplayer.tv.ui.MainActivity").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            runOnMainSync(() -> {
                try {
                    host.setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
                    Class<?> bridge = host.getClassLoader().loadClass("com.arvio.mergeproof.NativeArvioLoader");
                    Method install = bridge.getDeclaredMethod("installHomeButton", Activity.class);
                    install.setAccessible(true);
                    install.invoke(null, host);
                    View home = host.findViewById(0x7f0b07fe);
                    require(home != null && home.getParent() == host.findViewById(0x7f0b0213).getParent(), "Home not in native menu");
                    require("Home".contentEquals(((TextView)home.findViewById(0x7f0b0422)).getText()), "Home label missing");
                    host.findViewById(0x7f0b0213).requestFocus();
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            SystemClock.sleep(2000);
            screenshot("player-menu-expanded");
            sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
            SystemClock.sleep(2000);
            screenshot("player-menu-collapsed");
            runOnMainSync(() -> {
                TextView nativeLabel = host.findViewById(0x7f0b0213).findViewById(0x7f0b0422);
                TextView homeLabel = host.findViewById(0x7f0b07fe).findViewById(0x7f0b0422);
                require(nativeLabel.getVisibility() == homeLabel.getVisibility() &&
                    nativeLabel.getAlpha() == homeLabel.getAlpha(), "Home does not follow native collapse");
                ViewGroup logo = host.findViewById(0x7f0b026a);
                for (int i = 0; i < logo.getChildCount(); i++) {
                    View child = logo.getChildAt(i);
                    if (child.getTag() == null && child instanceof ImageView)
                        require(((ImageView) child).getDrawable() == null, "TiviMate lettering remains");
                }
            });
            runOnMainSync(() -> host.findViewById(0x7f0b0213).requestFocus());
            sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
            runOnMainSync(() -> require(host.findViewById(0x7f0b07fe).hasFocus(), "Remote Up cannot reach Home"));
            sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN);
            runOnMainSync(() -> require(host.findViewById(0x7f0b0213).hasFocus(), "Remote Down cannot return to Search"));
            sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
            sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER);
            SystemClock.sleep(5000);
            runOnMainSync(() -> {
                ViewGroup decor = (ViewGroup) host.getWindow().getDecorView();
                boolean mountedHome = false;
                for (int i = 0; i < decor.getChildCount(); i++)
                    if (decor.getChildAt(i).getClass().getName().equals("androidx.compose.ui.platform.ComposeView"))
                        mountedHome = true;
                require(mountedHome, "Keyboard Enter did not open Hub");
            });
            screenshot("home-return");
            if (guideFailure != null) throw guideFailure;
            result.putString("stream", "PASS: activation, native import, duplicate prevention, changed-line update, Home menu, EPG programmes and missing-guide repair\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", "FAIL: " + error + "\n");
            finish(Activity.RESULT_CANCELED, result);
        }
    }
    void provision(String user) throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        boolean[] ok = {false};
        runOnMainSync(() -> {
            try {
                host.getClassLoader().loadClass("com.arvio.mergeproof.PlayerLineProvisioner")
                    .getMethod("ensure", Activity.class, String.class, Runnable.class, Runnable.class)
                    .invoke(null, host, "http://127.0.0.1:8765/get.php?username=" + user + "&password=fixture&type=m3u_plus&output=ts",
                        (Runnable) () -> { ok[0] = true; done.countDown(); }, (Runnable) done::countDown);
            } catch (Exception error) { done.countDown(); }
        });
        require(done.await(90, TimeUnit.SECONDS) && ok[0], "Native provisioning failed: " + user);
    }
    int countPlaylists() throws Exception {
        for (String name : host.databaseList()) {
            if (name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")) continue;
            try (android.database.sqlite.SQLiteDatabase db = android.database.sqlite.SQLiteDatabase.openDatabase(
                    host.getDatabasePath(name).getPath(), null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
                 android.database.Cursor table = db.rawQuery("SELECT name FROM sqlite_master WHERE name='playlists'", null)) {
                if (!table.moveToFirst()) continue;
                try (android.database.Cursor rows = db.rawQuery("SELECT count(*) FROM playlists", null)) {
                    rows.moveToFirst(); return rows.getInt(0);
                }
            }
        }
        return 0;
    }
    void awaitGuide() throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 90000;
        while (SystemClock.elapsedRealtime() < deadline) {
            java.util.Set<Long> assignedChannels = new java.util.HashSet<>();
            java.util.Set<Long> programmeChannels = new java.util.HashSet<>();
            for (String name : host.databaseList()) {
                if (name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")) continue;
                try (android.database.sqlite.SQLiteDatabase db = android.database.sqlite.SQLiteDatabase.openDatabase(
                        host.getDatabasePath(name).getPath(), null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY);
                     android.database.Cursor table = db.rawQuery(
                         "SELECT name FROM sqlite_master WHERE name IN ('tvg_programs','tvg_channels')", null)) {
                    while (table.moveToNext()) {
                        boolean programmes = table.getString(0).equals("tvg_programs");
                        String query = programmes
                            ? "SELECT tvg_channel_id FROM tvg_programs WHERE title='Hub guide fixture'"
                            : "SELECT c.id FROM tvg_channels c JOIN playlist_tvg_source_assignments a " +
                              "ON a.tvg_source_id=c.tvg_source_id JOIN channels ch ON " +
                              "ch.playlist_id=a.playlist_id AND ch.tvg_id=c.xmltv_channel_id";
                        try (android.database.Cursor rows = db.rawQuery(query, null)) {
                            while (rows.moveToNext())
                                (programmes ? programmeChannels : assignedChannels).add(rows.getLong(0));
                        }
                    }
                }
            }
            assignedChannels.retainAll(programmeChannels);
            if (!assignedChannels.isEmpty()) return;
            SystemClock.sleep(500);
        }
        throw new IllegalStateException("EPG programmes missing or unassigned");
    }
    void removeGuideAssignments() {
        for (String name : host.databaseList()) {
            if (name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")) continue;
            try (android.database.sqlite.SQLiteDatabase db = android.database.sqlite.SQLiteDatabase.openDatabase(
                    host.getDatabasePath(name).getPath(), null, android.database.sqlite.SQLiteDatabase.OPEN_READWRITE);
                 android.database.Cursor table = db.rawQuery("SELECT name FROM sqlite_master WHERE name='playlist_tvg_source_assignments'", null)) {
                if (table.moveToFirst()) db.execSQL("DELETE FROM playlist_tvg_source_assignments");
            }
        }
    }
    void screenshot(String name) throws Exception {
        File dir = new File(host.getFilesDir(), "smoke");
        dir.mkdirs();
        try (FileOutputStream stream = new FileOutputStream(new File(dir, name + ".png"))) {
            getUiAutomation().takeScreenshot().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream);
        }
    }
    static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
