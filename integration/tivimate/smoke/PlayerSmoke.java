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
    private void verifyHubPlayerView() throws Exception {
        final Throwable[] failure = {null};
        final Object[] engine = {null};
        final View[] surface = {null};
        final Class<?>[] playerApi = {null};
        final CountDownLatch frame = new CountDownLatch(1);
        runOnMainSync(() -> {
            try {
                ViewGroup decor = (ViewGroup) host.getWindow().getDecorView();
                Context context = null;
                for (int i = 0; i < decor.getChildCount(); i++) {
                    View child = decor.getChildAt(i);
                    if (child.getClass().getName().equals("androidx.compose.ui.platform.ComposeView"))
                        context = child.getContext();
                }
                require(context != null, "Missing embedded playback context");
                // Android's inflater cache accepts constructors from parent
                // loaders. Reproduce native TV populating that cache first.
                Class<?> nativeAspect = host.getClassLoader().loadClass("androidx.media3.ui.AspectRatioFrameLayout");
                Class<?> hubAspect = context.getClassLoader().loadClass("androidx.media3.ui.AspectRatioFrameLayout");
                require(nativeAspect != hubAspect, "Expected isolated native and Hub Media3 classes");
                View nativeView = LayoutInflater.from(host).createView(
                    "androidx.media3.ui.AspectRatioFrameLayout", null, null);
                require(nativeView.getClass() == nativeAspect, "Native inflater was not primed");
                Class<?> type = context.getClassLoader().loadClass(
                    "com.arflix.tv.ui.screens.player.FullViewportSubtitlePlayerView");
                Constructor<?> constructor = type.getDeclaredConstructor(Context.class);
                constructor.setAccessible(true);
                View player = (View) constructor.newInstance(context);
                surface[0] = player;
                decor.addView(player, new ViewGroup.LayoutParams(-1, -1));
                ClassLoader loader = context.getClassLoader();
                Class<?> rendererType = loader.loadClass("androidx.media3.exoplayer.RenderersFactory");
                Class<?> factoryType = loader.loadClass("androidx.media3.exoplayer.DefaultRenderersFactory");
                Object renderers = factoryType.getConstructor(Context.class).newInstance(context);
                factoryType.getMethod("setExtensionRendererMode", int.class).invoke(renderers, 1);
                factoryType.getMethod("setEnableDecoderFallback", boolean.class).invoke(renderers, true);
                Class<?> builderType = loader.loadClass("androidx.media3.exoplayer.ExoPlayer$Builder");
                Object builder = builderType.getConstructor(Context.class).newInstance(context);
                builderType.getMethod("setRenderersFactory", rendererType).invoke(builder, renderers);
                engine[0] = builderType.getMethod("build").invoke(builder);
                playerApi[0] = loader.loadClass("androidx.media3.common.Player");
                Class<?> listenerType = loader.loadClass("androidx.media3.common.Player$Listener");
                Object listener = Proxy.newProxyInstance(loader, new Class<?>[]{listenerType}, (proxy, method, args) -> {
                    if (method.getName().equals("onRenderedFirstFrame")) frame.countDown();
                    if (method.getName().equals("onPlayerError")) {
                        failure[0] = (Throwable)args[0]; frame.countDown();
                    }
                    if (method.getName().equals("hashCode")) return System.identityHashCode(proxy);
                    if (method.getName().equals("equals")) return proxy == args[0];
                    if (method.getName().equals("toString")) return "HubPlaybackSmokeListener";
                    return null;
                });
                playerApi[0].getMethod("addListener", listenerType).invoke(engine[0], listener);
                type.getMethod("setPlayer", playerApi[0]).invoke(player, engine[0]);
                Class<?> itemType = loader.loadClass("androidx.media3.common.MediaItem");
                Object item = itemType.getMethod("fromUri", String.class)
                    .invoke(null, "http://127.0.0.1:8765/live/fixture/fixture/1.ts");
                playerApi[0].getMethod("setMediaItem", itemType).invoke(engine[0], item);
                playerApi[0].getMethod("prepare").invoke(engine[0]);
                playerApi[0].getMethod("play").invoke(engine[0]);
                android.util.Log.i("HUB_SMOKE", "PASS: embedded Hub PlayerView construction");
            } catch (Throwable error) { failure[0] = error; }
        });
        boolean rendered = failure[0] == null && frame.await(45, TimeUnit.SECONDS);
        runOnMainSync(() -> {
            try {
                if (engine[0] != null) playerApi[0].getMethod("release").invoke(engine[0]);
                if (surface[0] != null && surface[0].getParent() != null)
                    ((ViewGroup)surface[0].getParent()).removeView(surface[0]);
            } catch (Throwable error) { if (failure[0] == null) failure[0] = error; }
        });
        if (failure[0] != null) {
            android.util.Log.e("HUB_SMOKE", "Embedded Hub PlayerView failed", failure[0]);
            throw new Exception("Embedded Hub PlayerView failed", failure[0]);
        }
        require(rendered, "Hub playback did not render a video frame");
        android.util.Log.i("HUB_SMOKE", "PASS: embedded Hub playback rendered first frame");
    }
    public void onStart() {
        Bundle result = new Bundle();
        try {
            host = startActivitySync(new Intent().setClassName("com.arvio.tv.beta",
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
            assertTransitionFinished();
            screenshot("activation");
            verifyHubPlayerView();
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
            host = startActivitySync(new Intent().setClassName("com.arvio.tv.beta",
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
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            SystemClock.sleep(2000);
            screenshot("graphite-guide");
            verifyCategoryTabs();
            sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
            SystemClock.sleep(3000);
            sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
            SystemClock.sleep(1000);
            screenshot("graphite-player-controls");
            sendKeyDownUpSync(KeyEvent.KEYCODE_INFO);
            SystemClock.sleep(750);
            screenshot("graphite-player-info");
            dumpViews("player-info");
            runOnMainSync(() -> {
                View preview = host.findViewById(0x7f0b00eb);
                require(preview.getScaleX() == 1f && preview.getScaleY() == 1f &&
                    preview.getTranslationY() == 0f, "Guide preview transform leaked into fullscreen");
                View controls = host.getWindow().getDecorView().findViewWithTag("hub_graphite_controls");
                View card = controls.findViewById(0x7f0b0204);
                int[] position = new int[2];
                card.getLocationOnScreen(position);
                View decor = host.getWindow().getDecorView();
                require(card.isShown() && position[0] >= 0 && position[1] >= 0 &&
                    position[0]+card.getWidth() <= decor.getWidth() &&
                    position[1]+card.getHeight() <= decor.getHeight(),
                    "Player information card extends outside the app");
            });
            long pressTime = SystemClock.uptimeMillis();
            sendKeySync(new KeyEvent(pressTime, pressTime, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_CENTER, 0));
            SystemClock.sleep(600);
            sendKeySync(new KeyEvent(pressTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_DPAD_CENTER, 1, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                KeyEvent.FLAG_LONG_PRESS));
            sendKeySync(new KeyEvent(pressTime, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_DPAD_CENTER, 0));
            SystemClock.sleep(750);
            screenshot("graphite-player-actions");
            dumpViews("player-actions");
            // Back out of the fullscreen player's channel/group browser before
            // focusing the app sidebar. Hidden rows can accept requestFocus.
            for (int i = 0; i < 6; i++) {
                final boolean[] visible = {false};
                runOnMainSync(() -> visible[0] = host.findViewById(0x7f0b07fe).isShown());
                if (visible[0]) break;
                sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                SystemClock.sleep(750);
                screenshot("graphite-back-step-" + i);
            }
            for (int i = 0; i < 3; i++) {
                sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT);
                SystemClock.sleep(750);
                screenshot("graphite-menu-step-" + i);
            }
            runOnMainSync(() -> host.findViewById(0x7f0b0213).requestFocus());
            SystemClock.sleep(1000);
            screenshot("player-menu-expanded");
            dumpViews("expanded");
            runOnMainSync(() -> require(host.findViewById(0x7f0b07fe).isShown(),
                "Sidebar is hidden; cannot verify its appearance or navigation"));
            sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
            SystemClock.sleep(2000);
            screenshot("player-menu-collapsed");
            runOnMainSync(() -> {
                TextView nativeLabel = host.findViewById(0x7f0b0213).findViewById(0x7f0b0422);
                TextView homeLabel = host.findViewById(0x7f0b07fe).findViewById(0x7f0b0422);
                ImageView homeIcon = host.findViewById(0x7f0b07fe).findViewById(0x7f0b021f);
                require(homeIcon.getDrawable().getIntrinsicWidth() > 0 &&
                    homeIcon.getDrawable().getIntrinsicHeight() > 0 &&
                    homeIcon.getDrawable().getBounds().width() > 0 &&
                    homeIcon.getDrawable().getBounds().height() > 0, "Home icon has empty render bounds");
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
            // The Hub TV action starts on DOWN and may close before UP. Once
            // native Home focus is restored, that orphan UP must not reopen Hub.
            long hubDownTime = SystemClock.uptimeMillis();
            sendKeySync(new KeyEvent(hubDownTime, hubDownTime + 1, KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_ENTER, 0));
            SystemClock.sleep(1500);
            runOnMainSync(() -> {
                ViewGroup decor = (ViewGroup) host.getWindow().getDecorView();
                for (int i = 0; i < decor.getChildCount(); i++)
                    require(!decor.getChildAt(i).getClass().getName().equals("androidx.compose.ui.platform.ComposeView"),
                        "Hub TV key release reopened Home without a native Home key press");
            });
            android.util.Log.i("HUB_SMOKE", "PASS: orphan Hub TV key release did not reopen Home");
            // Instrumentation.sendKeyDownUpSync constructs unrelated downTime
            // values; a physical remote preserves the initial press timestamp.
            long homePress = SystemClock.uptimeMillis();
            sendKeySync(new KeyEvent(homePress, homePress, KeyEvent.ACTION_DOWN,
                KeyEvent.KEYCODE_ENTER, 0));
            sendKeySync(new KeyEvent(homePress, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP,
                KeyEvent.KEYCODE_ENTER, 0));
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
            assertTransitionFinished();
            if (guideFailure != null) throw guideFailure;
            result.putString("stream", "PASS: activation, native import, duplicate prevention, changed-line update, Home menu, EPG programmes and missing-guide repair\n");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", "FAIL: " + error + "\n");
            finish(Activity.RESULT_CANCELED, result);
        }
    }
    void dumpViews(String name) throws Exception {
        runOnMainSync(() -> {
            try (PrintWriter out = new PrintWriter(new File(host.getFilesDir(), "smoke/" + name + "-views.txt"))) {
                dumpView(host.getWindow().getDecorView(), out, 0);
            } catch (Exception e) { throw new RuntimeException(e); }
        });
    }
    void assertTransitionFinished() {
        runOnMainSync(() -> require(host.getWindow().getDecorView()
            .findViewWithTag("ARVIO_NATIVE_HOST_TRANSITION") == null,
            "Loading backing remained after Hub rendered"));
    }
    void verifyCategoryTabs() throws Exception {
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_UP);
        runOnMainSync(() -> require(host.getCurrentFocus() != null &&
            "HUB_GUIDE_TAB".equals(host.getCurrentFocus().getTag()) && host.getCurrentFocus().isSelected(),
            "Up did not return to active category tab"));
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT);
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT);
        runOnMainSync(() -> require(host.getCurrentFocus().isSelected(), "Left/Right did not navigate tabs"));
        sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
        runOnMainSync(() -> require(host.findViewById(0x7f0b0430).hasFocus(),
            "Back from tabs did not return to guide"));
        runOnMainSync(() -> {
            View sport = findTab(host.getWindow().getDecorView(), "Sport");
            require(sport != null, "Native Sport category not exposed as a tab");
            sport.requestFocus();
        });
        screenshot("graphite-tabs-focused");
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        SystemClock.sleep(1500);
        runOnMainSync(() -> {
            ViewGroup grid = host.findViewById(0x7f0b0430);
            require(grid != null && grid.getChildCount() == 1, "Sport tab did not filter native guide");
            TextView channel = grid.getChildAt(0).findViewById(0x7f0b03db);
            require(channel != null && "SPORT ONE".contentEquals(channel.getText()), "Sport tab selected wrong channel");
            require(findTab(host.getWindow().getDecorView(), "Sport").isSelected(),
                "Sport active tab did not follow native selection");
        });
        screenshot("graphite-sport-category");
        runOnMainSync(() -> findTab(host.getWindow().getDecorView(), "All groups ›").requestFocus());
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        SystemClock.sleep(750);
        runOnMainSync(() -> {
            ViewGroup groups = host.findViewById(0x7f0b0435);
            require(groups.isShown() && groups.hasFocus(), "All groups did not open original left category menu");
            for (int i = 0; i < groups.getChildCount(); i++) {
                TextView label = groups.getChildAt(i).findViewById(0x7f0b03ea);
                if (label != null && "News".contentEquals(label.getText())) {
                    groups.getChildAt(i).requestFocus();
                    return;
                }
            }
            throw new IllegalStateException("News missing from original category menu");
        });
        screenshot("original-left-categories");
        assertFilterViewport();
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        SystemClock.sleep(1000);
        runOnMainSync(() -> {
            ViewGroup grid = host.findViewById(0x7f0b0430);
            require(grid.getChildCount() == 1, "Original category menu did not filter guide");
            TextView channel = grid.getChildAt(0).findViewById(0x7f0b03db);
            require("NEWS 24".contentEquals(channel.getText()), "Original menu selected wrong channel");
            require(findTab(host.getWindow().getDecorView(), "News").isSelected(),
                "Filter shortcut did not follow original category menu");
        });
        screenshot("graphite-news-synced");
        runOnMainSync(() -> findTab(host.getWindow().getDecorView(), "All groups ›").requestFocus());
        SystemClock.sleep(400);
        screenshot("graphite-filter-overflow");
        assertFilterViewport();
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        selectOriginalGroup("International documentaries", KeyEvent.KEYCODE_DPAD_DOWN);
        SystemClock.sleep(1000);
        runOnMainSync(() -> {
            ViewGroup grid = host.findViewById(0x7f0b0430);
            require(grid.getChildCount() == 1, "Offscreen original category did not filter guide");
            TextView channel = grid.getChildAt(0).findViewById(0x7f0b03db);
            require("INTERNATIONAL DOCUMENTARIES".contentEquals(channel.getText()),
                "Wrong offscreen category selected");
            View shortcut = findTab(host.getWindow().getDecorView(), "International documentaries");
            require(shortcut != null && shortcut.isSelected(), "Offscreen category shortcut did not sync");
        });
        screenshot("graphite-large-category-synced");
        runOnMainSync(() -> findTab(host.getWindow().getDecorView(), "All groups ›").requestFocus());
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        selectOriginalGroup("All channels", KeyEvent.KEYCODE_DPAD_UP);
        SystemClock.sleep(750);
        runOnMainSync(() -> {
            View all = findTab(host.getWindow().getDecorView(), "All channels");
            require(all != null, "All channels tab missing");
            all.requestFocus();
        });
        sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
        SystemClock.sleep(1000);
        runOnMainSync(() -> {
            ViewGroup grid = host.findViewById(0x7f0b0430);
            require(grid.getChildCount() >= 6, "All channels did not restore the guide");
        });
        screenshot("graphite-tabs-guide");
        assertFilterViewport();
        // Exercise phone-like wide landscape bounds and restoration, not just
        // the 16:9 TV fixture used by the original appearance checks.
        try (android.os.ParcelFileDescriptor command =
                getUiAutomation().executeShellCommand("wm size 1080x2520")) {
            SystemClock.sleep(1500);
            assertFilterViewport();
            screenshot("graphite-phone-wide-filters");
        } finally {
            try (android.os.ParcelFileDescriptor command =
                    getUiAutomation().executeShellCommand("wm size 1080x1920")) {
                SystemClock.sleep(1500);
            }
        }
        assertFilterViewport();
    }
    void assertFilterViewport() {
        runOnMainSync(() -> {
            View decor = host.getWindow().getDecorView();
            HorizontalScrollView viewport = decor.findViewWithTag("HUB_GUIDE_FILTER_VIEWPORT");
            require(viewport != null && viewport.isShown(), "Filter viewport missing");
            int[] window = new int[2], bar = new int[2];
            decor.getLocationOnScreen(window);
            viewport.getLocationOnScreen(bar);
            int inset = Math.round(12 * host.getResources().getDisplayMetrics().density);
            require(bar[0] >= window[0] + inset &&
                bar[0] + viewport.getWidth() <= window[0] + decor.getWidth() - inset,
                "Filter bar extends beyond the visible app inset");
            require(viewport.getClipChildren() && viewport.getClipToPadding(),
                "Filter labels are not clipped to their scrolling viewport");
            ViewGroup tabs = (ViewGroup)viewport.getChildAt(0);
            float first = Float.MAX_VALUE, last = -Float.MAX_VALUE;
            for (int i = 0; i < tabs.getChildCount(); i++) {
                View tab = tabs.getChildAt(i);
                if (tab.getAlpha() == 0f) continue;
                float start = tab.getLeft() + tab.getTranslationX();
                float end = tab.getRight() + tab.getTranslationX();
                first = Math.min(first, start);
                last = Math.max(last, end);
                require(start >= viewport.getScrollX() &&
                    end <= viewport.getScrollX() + viewport.getWidth(),
                    "A partial filter tab is visible at the scrolling edge");
            }
            require(first != Float.MAX_VALUE, "No complete filter tabs visible");
            float leftGap = first - viewport.getScrollX();
            float rightGap = viewport.getScrollX() + viewport.getWidth() - last;
            require(Math.abs(leftGap-rightGap) <= 1f,
                "Visible filter tabs have uneven edge spacing");
        });
    }
    void selectOriginalGroup(String name, int direction) throws Exception {
        for (int i = 0; i < 25; i++) {
            final boolean[] selected = {false};
            runOnMainSync(() -> {
                View focus = host.getCurrentFocus();
                TextView label = focus == null ? null : focus.findViewById(0x7f0b03ea);
                selected[0] = label != null && name.contentEquals(label.getText());
            });
            if (selected[0]) {
                sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER);
                return;
            }
            sendKeyDownUpSync(direction);
            SystemClock.sleep(150);
        }
        throw new IllegalStateException("Cannot reach original category: " + name);
    }
    View findTab(View view, String name) {
        if ("HUB_GUIDE_TAB".equals(view.getTag()) && view instanceof TextView &&
                name.contentEquals(((TextView)view).getText())) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findTab(group.getChildAt(i), name);
                if (found != null) return found;
            }
        }
        return null;
    }
    void dumpView(View view, PrintWriter out, int depth) {
        int[] xy = new int[2]; view.getLocationOnScreen(xy);
        out.println(depth + " " + Integer.toHexString(view.getId()) + " " + view.getClass().getSimpleName() +
            " shown=" + view.isShown() + " alpha=" + view.getAlpha() + " xy=" + xy[0] + "," + xy[1] +
            " size=" + view.getWidth() + "," + view.getHeight() + " focus=" + view.hasFocus() +
            " tag=" + view.getTag());
        if (view instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) dumpView(((ViewGroup)view).getChildAt(i), out, depth + 1);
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
        return Integer.parseInt(query(false, "SELECT count(*) FROM playlists")[0][0]);
    }
    String[][] query(boolean programmes, String sql) throws Exception {
        return (String[][]) host.getClassLoader().loadClass("com.arvio.mergeproof.NativePlayerDatabase")
            .getMethod("query", Context.class, boolean.class, String.class, String[].class)
            .invoke(null, host, programmes, sql, new String[0]);
    }
    void awaitGuide() throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 90000;
        while (SystemClock.elapsedRealtime() < deadline) {
            java.util.Set<String> assignedChannels = new java.util.HashSet<>();
            java.util.Set<String> programmeChannels = new java.util.HashSet<>();
            for (String[] row : query(false, "SELECT c.id FROM tvg_channels c JOIN playlist_tvg_source_assignments a " +
                    "ON a.tvg_source_id=c.tvg_source_id JOIN channels ch ON " +
                    "ch.playlist_id=a.playlist_id AND ch.tvg_id=c.xmltv_channel_id")) assignedChannels.add(row[0]);
            for (String[] row : query(true, "SELECT tvg_channel_id FROM tvg_programs WHERE title='Wild Horizons'"))
                programmeChannels.add(row[0]);
            assignedChannels.retainAll(programmeChannels);
            if (!assignedChannels.isEmpty()) return;
            SystemClock.sleep(500);
        }
        throw new IllegalStateException("EPG programmes missing or unassigned");
    }
    void removeGuideAssignments() throws Exception {
        java.util.List<Long[]> assignments = new java.util.ArrayList<>();
        for (String[] row : query(false, "SELECT playlist_id,tvg_source_id FROM playlist_tvg_source_assignments"))
            assignments.add(new Long[]{Long.valueOf(row[0]), row[1] == null ? null : Long.valueOf(row[1])});
        // Mutate through the same Room connection pool as the application.
        ClassLoader loader = host.getClassLoader();
        Class<?> adapter = loader.loadClass("com.arvio.mergeproof.PlayerEpgProvisioner");
        Constructor<?> constructor = adapter.getDeclaredConstructor(Context.class, long.class, String.class);
        constructor.setAccessible(true);
        Object companion = loader.loadClass("ar.tvplayer.core.data.database.TvPlayerDatabase").getField("ᵱᵽʡᵚ").get(null);
        Object database = companion.getClass().getMethod("ᵱᵽʡᵚ").invoke(companion);
        Object dao = database.getClass().getMethod("ˊᵨᵧ").invoke(database);
        Field roomField = adapter.getDeclaredField("room");
        roomField.setAccessible(true);
        Method remove = adapter.getDeclaredMethod("removeAssignment", Long.class);
        remove.setAccessible(true);
        for (Long[] row : assignments) {
            Object instance = constructor.newInstance(host, row[0], "");
            roomField.set(instance, dao.getClass().getField("ᵲᵶᵳˈ").get(dao));
            remove.invoke(instance, row[1]);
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
