package com.arvio.mergeproof;

import android.app.Activity;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import java.io.File;
import java.lang.reflect.*;
import java.util.ArrayList;
import org.json.JSONObject;

/**
 * Adapter for the pinned 5.3.3 playlist wizard. All writes go through its own
 * load/add/update ViewModels, so Room invalidation and guide refresh still run.
 * Credentials stay in-process and in the player's normal private playlist DB.
 */
public final class PlayerLineProvisioner {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Operation active;

    public static void ensure(Activity host, String m3u, Runnable ready, Runnable failed) {
        if (Looper.myLooper() != Looper.getMainLooper()) throw new IllegalStateException("Main thread required");
        try {
            Uri uri = Uri.parse(m3u);
            String username = uri.getQueryParameter("username");
            String password = uri.getQueryParameter("password");
            if (username == null || password == null || uri.getHost() == null)
                throw new IllegalArgumentException("Activation line unavailable");
            String server = uri.buildUpon().path("").clearQuery().fragment(null).build().toString();
            String url = "xc:" + new JSONObject().put("h", server).put("u", username)
                .put("p", password).put("o", "ts").toString();
            String epg = Uri.parse(server).buildUpon().appendPath("xmltv.php")
                .appendQueryParameter("username", username).appendQueryParameter("password", password).build().toString();
            if (active != null) {
                if (sameLine(active.url, url)) {
                    active.ready.add(ready);
                    active.failed.add(failed);
                } else {
                    // Re-evaluate after the current native transaction has finished.
                    active.ready.add(() -> ensure(host, m3u, ready, failed));
                    active.failed.add(() -> ensure(host, m3u, ready, failed));
                }
                return;
            }
            active = new Operation(host, url, epg, ready, failed);
            active.start();
        } catch (Exception error) {
            // Do not log exception messages: network/parser errors can include credentials.
            android.util.Log.e("ARVIO_LINE", "Activation import could not start");
            failed.run();
        }
    }

    private static boolean sameLine(String a, String b) {
        try {
            JSONObject x = new JSONObject(a.substring(3)), y = new JSONObject(b.substring(3));
            return x.getString("h").replaceAll("/+$", "").equals(y.getString("h").replaceAll("/+$", ""))
                && x.getString("u").equals(y.getString("u")) && x.getString("p").equals(y.getString("p"));
        } catch (Exception ignored) { return a.equals(b); }
    }

    private static final class Operation {
        final Activity host;
        final String url;
        final String epg;
        final ClassLoader loader;
        final ArrayList<Runnable> ready = new ArrayList<>(), failed = new ArrayList<>();
        final ArrayList<Object[]> observers = new ArrayList<>();
        long ownedId;
        boolean done;
        Operation(Activity host, String url, String epg, Runnable ready, Runnable failed) {
            this.host = host; this.url = url; this.epg = epg; this.loader = host.getClassLoader();
            this.ready.add(ready); this.failed.add(failed);
        }
        Class<?> type(String name) throws Exception { return Class.forName(name, true, loader); }
        void start() {
            new Thread(() -> {
                try {
                    long match = findPlaylist();
                    if (match > 0) new PlayerEpgProvisioner(host, match, epg).ensure();
                    MAIN.post(() -> {
                        if (match > 0) finish(true);
                        else {
                            try { load(); } catch (Exception error) { finish(false); }
                        }
                    });
                } catch (Exception error) { MAIN.post(() -> finish(false)); }
            }, "hub-activation-line").start();
        }
        long findPlaylist() throws Exception {
            long saved = host.getSharedPreferences("hub-player-line", 0).getLong("owned_id", 0);
            for (String name : host.databaseList()) {
                if (name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")) continue;
                File file = host.getDatabasePath(name);
                try (SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY)) {
                    try (Cursor table = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='playlists'", null)) {
                        if (!table.moveToFirst()) continue;
                    }
                    try (Cursor rows = db.rawQuery("SELECT id,url,is_enabled FROM playlists", null)) {
                        while (rows.moveToNext()) {
                            long id = rows.getLong(0);
                            if (id == saved) ownedId = id;
                            if (sameLine(rows.getString(1), url) && rows.getInt(2) != 0) return id;
                        }
                    }
                }
            }
            return 0;
        }
        void load() throws Exception {
            Object vm = type("ᵕᵣ").getConstructor(long.class, String.class, boolean.class, boolean.class, boolean.class)
                .newInstance(ownedId, url, true, true, false);
            observe(vm.getClass().getField("ʽˈˋ").get(vm), result -> {
                Object parsed = result.getClass().getField("ᵲᵶᵳˈ").get(result);
                if (parsed == null) { finish(false); return; }
                save(parsed);
            });
            android.util.Log.i("ARVIO_LINE", "Verified activation line loading in native player");
        }
        void save(Object parsed) throws Exception {
            Object vm, block;
            if (ownedId == 0) {
                vm = type("ᵙʡ").getConstructor().newInstance();
                block = type("ˌˇᵔᵲ").getConstructor(Object.class, Object.class, Object.class, Object.class,
                    type("ᵙˊ"), int.class).newInstance("Hub activation", epg, parsed, vm, null, 6);
            } else {
                vm = type("ᵭᵕᵘʽ").getConstructor().newInstance();
                block = type("ᵹᵝᵶ").getConstructor(long.class, String.class, boolean.class, boolean.class,
                    boolean.class, type("ˌʿʿᵜ"), type("ᵭᵕᵘʽ"), type("ᵙˊ"))
                    .newInstance(ownedId, url, true, true, false, parsed, vm, null);
            }
            observe(vm.getClass().getField("ʽˈˋ").get(vm), result -> {
                boolean success = false;
                for (Field field : result.getClass().getFields())
                    if (field.getType() == boolean.class) success = field.getBoolean(result);
                if (!success) { finish(false); return; }
                new Thread(() -> {
                    try {
                        long id = findPlaylist();
                        if (id > 0) new PlayerEpgProvisioner(host, id, epg).ensure();
                        if (id > 0) host.getSharedPreferences("hub-player-line", 0).edit().putLong("owned_id", id).commit();
                        MAIN.post(() -> finish(id > 0));
                    } catch (Exception error) { MAIN.post(() -> finish(false)); }
                }, "hub-activation-confirm").start();
            });
            Object scope = type("ᵺᵭ").getMethod("ᵲᵶᵳˈ", type("ᵱᵚ")).invoke(null, vm);
            type("ᵲᵧˇ").getMethod("ᵱʡˏ", type("ᵬᵘᐧ"), type("ᵩᵖᵥ"), int.class, type("ʾᵰ"), int.class)
                .invoke(null, scope, null, 0, block, 3);
        }
        interface Result { void accept(Object value) throws Exception; }
        void observe(Object data, Result callback) throws Exception {
            Class<?> observerType = type("ᵪʗːᵚ");
            final boolean[] delivered = {false};
            Object observer = Proxy.newProxyInstance(loader, new Class<?>[]{observerType}, (proxy, method, args) -> {
                if (method.getDeclaringClass() == Object.class) {
                    if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                    if (method.getName().equals("equals")) return proxy == args[0];
                    return "HubLineObserver";
                }
                if (!done && !delivered[0] && args != null && args.length == 1 && args[0] != null) {
                    delivered[0] = true;
                    try { callback.accept(args[0]); } catch (Exception error) { finish(false); }
                }
                return null;
            });
            observers.add(new Object[]{data, observer});
            type("ᵢᵩ").getMethod("ᵻˈᵦʼ", observerType).invoke(data, observer);
        }
        void finish(boolean success) {
            if (done) return;
            done = true;
            for (Object[] pair : observers) {
                try { type("ᵢᵩ").getMethod("ᵱᵽʡᵚ", type("ᵪʗːᵚ")).invoke(pair[0], pair[1]); }
                catch (Exception ignored) {}
            }
            active = null;
            android.util.Log.i("ARVIO_LINE", success ? "Activation playlist ready" : "Activation playlist import failed");
            for (Runnable callback : new ArrayList<>(success ? ready : failed)) callback.run();
        }
    }
}
