package com.arvio.mergeproof;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.lang.reflect.*;
import java.util.concurrent.*;

/** Pinned native EPG source/assignment APIs, including repair of candidate 457. */
final class PlayerEpgProvisioner {
    private final Context context;
    private final ClassLoader loader;
    private final long playlist;
    private final String url;
    private Object room;
    private Object dao;

    PlayerEpgProvisioner(Context context, long playlist, String url) {
        this.context = context; this.loader = context.getClassLoader();
        this.playlist = playlist; this.url = url;
    }
    private Class<?> type(String name) throws Exception { return Class.forName(name, true, loader); }

    /** Runs off the main thread; uses Room for writes and native refresh scheduling. */
    void ensure() throws Exception {
        try {
            ensureInternal();
        } catch (Exception error) {
            Throwable cause = error instanceof InvocationTargetException ? error.getCause() : error;
            android.util.Log.e("ARVIO_LINE", "EPG repair error type: " + cause.getClass().getName());
            for (StackTraceElement frame : cause.getStackTrace()) {
                // Stack locations only: exception messages can contain line credentials.
                android.util.Log.e("ARVIO_LINE", "EPG repair location: " + frame.toString());
            }
            throw error;
        }
    }
    private void ensureInternal() throws Exception {
        boolean assigned = false;
        long source = 0, updated = 0;
        for (String name : context.databaseList()) {
            if (name.endsWith("-wal") || name.endsWith("-shm") || name.endsWith("-journal")) continue;
            try (SQLiteDatabase db = SQLiteDatabase.openDatabase(context.getDatabasePath(name).getPath(), null, SQLiteDatabase.OPEN_READONLY);
                 Cursor tables = db.rawQuery("SELECT name FROM sqlite_master WHERE name='tvg_sources'", null)) {
                if (!tables.moveToFirst()) continue;
                try (Cursor rows = db.rawQuery("SELECT s.id,s.last_update_time FROM tvg_sources s " +
                        "JOIN playlist_tvg_source_assignments a ON a.tvg_source_id=s.id " +
                        "WHERE a.playlist_id=? AND s.url=?", new String[]{Long.toString(playlist), url})) {
                    if (rows.moveToFirst()) { assigned = true; source = rows.getLong(0); updated = rows.getLong(1); }
                }
            }
        }
        if (!assigned) {
            android.util.Log.i("ARVIO_LINE", "Repairing activation EPG assignment");
            Object companion = type("ar.tvplayer.core.data.database.TvPlayerDatabase").getField("ᵱᵽʡᵚ").get(null);
            Object database = companion.getClass().getMethod("ᵱᵽʡᵚ").invoke(companion);
            dao = database.getClass().getMethod("ˊᵨᵧ").invoke(database);
            room = dao.getClass().getField("ᵲᵶᵳˈ").get(dao);
            source = ((Number) await(continuation -> {
                Object block = type("ᵸᵸˈ").getConstructor(boolean.class, String.class, boolean.class, type("ᵙˊ"))
                    .newInstance(true, url, false, continuation);
                return block.getClass().getMethod("ˊᵙᵾᵲ", Object.class)
                    .invoke(block, type("ᵹːᵱˋ").getField("ᵲᵶᵳˈ").get(null));
            })).longValue();
            android.util.Log.i("ARVIO_LINE", "Native EPG source resolved");
            if (source <= 0) throw new IllegalStateException("EPG source unavailable");
            // Insert first so a failed repair never removes the previous guide.
            Object entity = type("ˑᵻᵼ").getConstructor(long.class, long.class, Long.class, int.class)
                .newInstance(0L, playlist, Long.valueOf(source), -1);
            Object insert = type("ʽᵦᵺ").getConstructor(Object.class, Object.class, type("ᵙˊ"), int.class)
                .newInstance(dao, entity, null, 19);
            transaction(insert);
            long oldSource = context.getSharedPreferences("hub-player-line", 0).getLong("epg_source_" + playlist, 0);
            if (oldSource > 0 && oldSource != source) removeAssignment(Long.valueOf(oldSource));
            // 457 imported an empty EPG URL, which creates a default/null assignment.
            removeAssignment(null);
            context.getSharedPreferences("hub-player-line", 0).edit()
                .putLong("epg_source_" + playlist, source).commit();
        }
        if (!assigned || updated == 0) {
            type("ᵠٴˎˋ").getMethod("ᵷᵺʾᵖ", boolean.class).invoke(null, false);
            android.util.Log.i("ARVIO_LINE", "Activation EPG assigned; native refresh requested");
        }
        context.getSharedPreferences("hub-player-line", 0).edit()
            .putLong("epg_source_" + playlist, source).commit();
    }
    private void removeAssignment(Long source) throws Exception {
        Object remove = type("ᵕᵨᵢ").getConstructor(int.class, long.class, type("ᵙˊ"), Long.class)
            .newInstance(1, playlist, null, source);
        transaction(remove);
    }
    private void transaction(Object callback) throws Exception {
        await(continuation -> type("ᵗʓ").getMethod("ˈᵲᵢ", type("ᵙˊ"), type("ʾᵰ"), type("ᵪᵖᵯ"),
            boolean.class, boolean.class).invoke(null, continuation, callback, room, false, true));
    }
    private interface SuspendCall { Object invoke(Object continuation) throws Exception; }
    private Object await(SuspendCall call) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        Object[] value = {null};
        Object dispatcher = type("ˏˀᵨ").getField("ᵜᵪʾ").get(null);
        Object continuation = Proxy.newProxyInstance(loader, new Class<?>[]{type("ᵙˊ")}, (proxy, method, args) -> {
            if (method.getName().equals("ᵮᵣᵗˈ")) return dispatcher;
            if (method.getName().equals("ᵨᵣ")) { value[0] = args[0]; latch.countDown(); return null; }
            if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
            if (method.getName().equals("equals")) return proxy == args[0];
            return "HubEpgContinuation";
        });
        Object result = call.invoke(continuation);
        Object suspended = type("ʽˌᵟ").getField("ˌᴵ").get(null);
        if (result == suspended) {
            if (!latch.await(60, TimeUnit.SECONDS)) throw new IllegalStateException("EPG operation timed out");
            result = value[0];
        }
        type("ᵟˌᵫ").getMethod("ˊˌˊ", Object.class).invoke(null, result);
        return result;
    }
}
