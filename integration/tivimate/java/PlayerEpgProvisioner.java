package com.arvio.mergeproof;

import android.content.Context;
import java.lang.reflect.*;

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
        for (String[] row : NativePlayerDatabase.query(context, false,
                "SELECT id,last_update_time FROM tvg_sources WHERE url=?", new String[]{url})) {
            source = Long.parseLong(row[0]); updated = Long.parseLong(row[1]);
        }
        assigned = NativePlayerDatabase.query(context, false,
            "SELECT id FROM playlist_tvg_source_assignments WHERE playlist_id=? AND tvg_source_id=?",
            new String[]{Long.toString(playlist), Long.toString(source)}).length > 0;
        if (!assigned) {
            android.util.Log.i("ARVIO_LINE", "Repairing activation EPG assignment");
            Object companion = type("ar.tvplayer.core.data.database.TvPlayerDatabase").getField("ᵱᵽʡᵚ").get(null);
            Object database = companion.getClass().getMethod("ᵱᵽʡᵚ").invoke(companion);
            dao = database.getClass().getMethod("ˊᵨᵧ").invoke(database);
            room = dao.getClass().getField("ᵲᵶᵳˈ").get(dao);
            if (source == 0) {
                source = ((Number) await(continuation -> {
                    Object block = type("ᵸᵸˈ").getConstructor(boolean.class, String.class, boolean.class, type("ᵙˊ"))
                        .newInstance(true, url, false, continuation);
                    return block.getClass().getMethod("ˊᵙᵾᵲ", Object.class)
                        .invoke(block, type("ᵹːᵱˋ").getField("ᵲᵶᵳˈ").get(null));
                })).longValue();
            }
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
    private Object await(NativePlayerDatabase.SuspendCall call) throws Exception {
        return NativePlayerDatabase.await(loader, call);
    }
}
