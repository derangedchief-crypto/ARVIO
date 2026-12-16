package com.arvio.mergeproof;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import java.lang.reflect.Method;
import java.util.WeakHashMap;

/** Uses the pinned 5.3.3 player's explicit play/pause control, never a toggle. */
final class PlayerPlaybackGate implements Runnable {
    private static final WeakHashMap<Activity, PlayerPlaybackGate> gates = new WeakHashMap<>();
    private final Activity host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean paused;
    private boolean stopped;
    private boolean reportedError;

    private PlayerPlaybackGate(Activity host) { this.host = host; }

    static void begin(Activity host) {
        if (gates.containsKey(host)) return;
        PlayerPlaybackGate gate = new PlayerPlaybackGate(host);
        gates.put(host, gate);
        gate.run();
    }

    static void end(Activity host) {
        PlayerPlaybackGate gate = gates.remove(host);
        if (gate == null) return;
        gate.stopped = true;
        gate.handler.removeCallbacks(gate);
        if (gate.paused && !host.isFinishing() && !host.isDestroyed()) {
            gate.command(true);
        }
    }

    @Override public void run() {
        if (stopped) return;
        if (host.isFinishing() || host.isDestroyed()) {
            end(host);
            return;
        }
        // The player can bind asynchronously after the startup hook, or rebind
        // when returning from the background. Keep explicit pause enforced.
        boolean handled = command(false);
        if (handled && !paused) {
            paused = true;
            android.util.Log.i("ARVIO_PLAYBACK_GATE", "TV pause accepted while Home is open");
        }
        handler.postDelayed(this, 250);
    }

    private boolean command(boolean play) {
        View control = find(host.getWindow().getDecorView());
        if (control == null) return false;
        try {
            // Confirmed against CustomPlayerControlView: MEDIA_PLAY calls this
            // with TRUE; MEDIA_PAUSE with FALSE. No key dispatch/focus changes.
            Method method = control.getClass().getMethod("ᵔᵖᵹᵫ", Boolean.class);
            return Boolean.TRUE.equals(method.invoke(control, Boolean.valueOf(play)));
        } catch (ReflectiveOperationException error) {
            if (!reportedError) {
                reportedError = true;
                android.util.Log.e("ARVIO_PLAYBACK_GATE", "Player control unavailable", error);
            }
            return false;
        }
    }

    private static View find(View view) {
        if (view.getClass().getName().equals("ar.tvplayer.tv.player.ui.CustomPlayerControlView")) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = find(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
}
