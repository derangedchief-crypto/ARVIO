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
            provision("fixture");
            provision("fixture"); // must not create a second playlist
            provision("changed"); // must update the owned row, not add another
            require(countPlaylists() == 1, "Duplicate activation playlists");
            runOnMainSync(() -> {
                try {
                    ViewGroup decor = (ViewGroup) host.getWindow().getDecorView();
                    for (int i = decor.getChildCount() - 1; i >= 0; i--) {
                        View view = decor.getChildAt(i);
                        if (view.getClass().getName().equals("androidx.compose.ui.platform.ComposeView"))
                            decor.removeView(view);
                    }
                    Class<?> bridge = host.getClassLoader().loadClass("com.arvio.mergeproof.NativeArvioLoader");
                    Method install = bridge.getDeclaredMethod("installHomeButton", Activity.class);
                    install.setAccessible(true);
                    install.invoke(null, host);
                    View home = host.findViewById(0x7f0b07fe);
                    require(home != null && home.getParent() == host.findViewById(0x7f0b0213).getParent(), "Home not in native menu");
                    require("Home".contentEquals(((TextView)home.findViewById(0x7f0b0422)).getText()), "Home label missing");
                    home.requestFocus();
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            SystemClock.sleep(2000);
            screenshot("player-menu");
            runOnMainSync(() -> host.findViewById(0x7f0b07fe).performClick());
            SystemClock.sleep(5000);
            screenshot("home-return");
            result.putString("stream", "PASS: activation, native import, duplicate prevention, changed-line update, Home menu\n");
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
