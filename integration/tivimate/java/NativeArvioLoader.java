package com.arvio.mergeproof;

import android.app.Activity;
import android.content.pm.ApplicationInfo;
import android.content.res.Resources;
import android.graphics.Color;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import dalvik.system.DexClassLoader;
import java.io.*;
import java.lang.reflect.Method;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Loads the source-built ARVIO UI from an APK asset, not a second installation.
 * ARVIO gets its own classloader/resources; TiviMate keeps its native startup.
 */
public final class NativeArvioLoader {
    private static final String TAG = "ARVIO_NATIVE_HOST";
    private static boolean shown;
    private static ClassLoader uiLoader;
    private static File uiApk;
    private static Resources uiResources;

    public static boolean handleInstallResult(Activity host, android.content.Intent intent) {
        if (uiLoader == null) return false;
        try {
            return (Boolean)uiLoader.loadClass("com.arflix.tv.embedding.EmbeddedArvio")
                .getMethod("handleInstallResult", Activity.class, Resources.class, ClassLoader.class, android.content.Intent.class)
                .invoke(null, host, uiResources, uiLoader, intent);
        } catch (Exception error) {
            android.util.Log.e(TAG, "Embedded installer callback unavailable", error);
            return false;
        }
    }

    public static void show(Activity host) {
        if (host.isFinishing()) return;
        if (shown) {
            installHomeButton(host);
            return;
        }
        shown = true;
        openHome(host);
    }

    private static void openHome(Activity host) {
        PlayerPlaybackGate.begin(host);
        ViewGroup decor = (ViewGroup) host.getWindow().getDecorView();
        LinearLayout loading = new LinearLayout(host);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        loading.setBackgroundColor(Color.rgb(21, 22, 23));
        loading.setTag(TAG + "_TRANSITION");
        loading.setClickable(true);
        TextView label = new TextView(host);
        // Keep the transition visually quiet. Recovery controls belong only to
        // a failed load, not every launch and return from the player.
        label.setVisibility(View.GONE);
        label.setTextColor(Color.WHITE);
        label.setTextSize(24);
        loading.addView(label);
        Button openTv = new Button(host);
        openTv.setText("Return to TV");
        openTv.setVisibility(View.GONE);
        openTv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
            decor.removeView(loading);
            PlayerPlaybackGate.end(host);
            installHomeButton(host);
            }
        });
        loading.addView(openTv);
        decor.addView(loading, new ViewGroup.LayoutParams(-1, -1));
        new Thread(new Runnable() {
            @Override public void run() {
            try {
                awaitPlayerNativeInitialization(host);
                android.util.Log.i(TAG, "Preparing embedded runtime after player native initialization");
                prepare(host);
                host.runOnUiThread(new Runnable() {
                    @Override public void run() {
                    if (host.isFinishing() || host.isDestroyed() || loading.getParent() == null) return;
                    try {
                        Class<?> bridge = uiLoader.loadClass("com.arflix.tv.embedding.EmbeddedArvio");
                        Method attach = bridge.getMethod("show", Activity.class, Resources.class, ClassLoader.class);
                        int childCount = decor.getChildCount();
                        attach.invoke(null, host, uiResources, uiLoader);
                        if (decor.getChildCount() != childCount + 1)
                            throw new IllegalStateException("Expected one embedded root view");
                        View root = decor.getChildAt(childCount);
                        root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                            public void onViewAttachedToWindow(View view) {}
                            public void onViewDetachedFromWindow(View view) {
                                view.removeOnAttachStateChangeListener(this);
                                decor.removeView(loading);
                                // Run after the embedded close releases focus and ViewModels.
                                decor.post(new Runnable() {
                                    @Override public void run() {
                                    PlayerPlaybackGate.end(host);
                                    if (!host.isFinishing() && !host.isDestroyed() && decor.isAttachedToWindow())
                                        installHomeButton(host);
                                    }
                                });
                            }
                        });
                        // Keep the neutral backing until Compose actually draws;
                        // attaching a root alone does not mean its first frame is ready.
                        root.getViewTreeObserver().addOnDrawListener(new android.view.ViewTreeObserver.OnDrawListener() {
                            boolean drawn;
                            public void onDraw() {
                                if (drawn) return;
                                drawn = true;
                                root.post(() -> {
                                    if (root.getViewTreeObserver().isAlive())
                                        root.getViewTreeObserver().removeOnDrawListener(this);
                                    decor.removeView(loading);
                                });
                            }
                        });
                        android.util.Log.i(TAG, "Source-built native ARVIO view attached");
                    } catch (Throwable error) {
                        label.setText("Hub could not start. You can return to TV.");
                        label.setVisibility(View.VISIBLE);
                        openTv.setVisibility(View.VISIBLE);
                        openTv.requestFocus();
                        android.util.Log.e(TAG, "Native ARVIO attach failed", error);
                    }
                    }
                });
            } catch (Throwable error) {
                android.util.Log.e(TAG, "Native ARVIO loading failed", error);
                host.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        label.setText("Hub could not load. You can return to TV.");
                        label.setVisibility(View.VISIBLE);
                        openTv.setVisibility(View.VISIBLE);
                        openTv.requestFocus();
                    }
                });
            }
            }
        }, "arvio-ui-loader").start();
    }

    private static void awaitPlayerNativeInitialization(Activity host) throws Exception {
        // The pinned player's native loader counts this latch down only AFTER
        // System.loadLibrary returns. Loading ARVIO's native dependencies on the
        // main thread meanwhile can block Runtime's global library-load monitor.
        // Wait on the loader thread, leaving the main looper free for JNI startup.
        Class<?> state = Class.forName("ar.tvplayer.core.domain.ᵻʽᵯ", true, host.getClassLoader());
        Object value = state.getField("ːˏᵟᵯ").get(null);
        if (!(value instanceof java.util.concurrent.CountDownLatch))
            throw new IOException("Unexpected player native initialization state");
        android.util.Log.i(TAG, "Waiting for player native initialization on loader thread");
        if (!((java.util.concurrent.CountDownLatch) value).await(30, java.util.concurrent.TimeUnit.SECONDS))
            throw new IOException("Player native initialization did not complete within 30 seconds");
        android.util.Log.i(TAG, "Player native initialization completed");
    }

    private static void installHomeButton(Activity host) {
        ViewGroup decor = (ViewGroup) host.getWindow().getDecorView();
        if (host.isFinishing() || host.isDestroyed()) return;
        View home = decor.findViewById(0x7f0b07fe);
        if (home == null) {
            android.util.Log.e(TAG, "Native Home menu row missing");
            return;
        }
        TextView title = home.findViewById(0x7f0b0422);
        android.widget.ImageView icon = home.findViewById(0x7f0b021f);
        title.setText("Home");
        android.graphics.Path house = new android.graphics.Path();
        house.moveTo(2, 11); house.lineTo(12, 2); house.lineTo(22, 11);
        house.lineTo(19, 11); house.lineTo(19, 22); house.lineTo(14, 22);
        house.lineTo(14, 15); house.lineTo(10, 15); house.lineTo(10, 22);
        house.lineTo(5, 22); house.lineTo(5, 11); house.close();
        android.graphics.drawable.ShapeDrawable homeIcon = new android.graphics.drawable.ShapeDrawable(
            new android.graphics.drawable.shapes.PathShape(house, 24, 24));
        homeIcon.getPaint().setColor(Color.WHITE);
        int iconSize = Math.round(24 * host.getResources().getDisplayMetrics().density);
        homeIcon.setIntrinsicWidth(iconSize);
        homeIcon.setIntrinsicHeight(iconSize);
        if (icon.getDrawable() == null ||
                !icon.getDrawable().getClass().getName().startsWith("com.arvio.mergeproof.GraphiteChrome"))
            icon.setImageDrawable(homeIcon);
        home.setContentDescription("Return to Hub");
        home.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
            openHome(host);
            }
        });
        home.setNextFocusDownId(0x7f0b0213);
        View search = decor.findViewById(0x7f0b0213);
        if (search != null) search.setNextFocusUpId(home.getId());
        home.setFocusable(true);
        home.setFocusableInTouchMode(true);
        home.setOnFocusChangeListener((view, focused) -> {
            if (search != null && search.getOnFocusChangeListener() != null)
                search.getOnFocusChangeListener().onFocusChange(search, focused);
        });
        installSidebarKeys(host);
        installHubLogo(host);
        GraphiteChrome.install(host);
        if (home.getTag() == null) {
            home.setTag(TAG + "_SIDEBAR");
            // Native menu animations update Search's label, not our added row.
            // Mirror that state at draw time, including intermediate alpha.
            decor.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
                public boolean onPreDraw() {
                    TextView searchTitle = search == null ? null : search.findViewById(0x7f0b0422);
                    if (searchTitle != null) {
                        title.setVisibility(searchTitle.getVisibility());
                        title.setAlpha(searchTitle.getAlpha());
                        title.setTranslationX(searchTitle.getTranslationX());
                        ViewGroup logo = host.findViewById(0x7f0b026a);
                        if (logo != null) {
                            View full = logo.findViewWithTag(TAG + "_LOGO");
                            View compact = logo.findViewWithTag(TAG + "_ICON");
                            boolean expanded = searchTitle.getVisibility() == View.VISIBLE && searchTitle.getAlpha() > 0.5f;
                            if (full != null) full.setVisibility(expanded ? View.VISIBLE : View.GONE);
                            if (compact != null) compact.setVisibility(expanded ? View.GONE : View.VISIBLE);
                        }
                    }
                    return true;
                }
            });
        }
        playerFullscreen(host);
        android.util.Log.i(TAG, "Home return control added to native menu");
    }

    private static void installSidebarKeys(Activity host) {
        android.view.Window.Callback callback = host.getWindow().getCallback();
        if (java.lang.reflect.Proxy.isProxyClass(callback.getClass()) &&
                java.lang.reflect.Proxy.getInvocationHandler(callback) instanceof SidebarKeys) return;
        host.getWindow().setCallback((android.view.Window.Callback) java.lang.reflect.Proxy.newProxyInstance(
            android.view.Window.Callback.class.getClassLoader(),
            new Class<?>[]{android.view.Window.Callback.class}, new SidebarKeys(host, callback)));
    }

    /** Intercept only the new sidebar edge, before native fixed-list navigation. */
    private static final class SidebarKeys implements java.lang.reflect.InvocationHandler {
        private final Activity host;
        private final android.view.Window.Callback delegate;
        private int homeKey = -1;
        private int homeDevice;
        private long homeDownTime;
        SidebarKeys(Activity host, android.view.Window.Callback delegate) {
            this.host = host; this.delegate = delegate;
        }
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getName().equals("dispatchKeyEvent")) {
                android.view.KeyEvent event = (android.view.KeyEvent) args[0];
                if (GraphiteGuideHeader.dispatch(host, event)) return true;
                View home = host.findViewById(0x7f0b07fe);
                View search = host.findViewById(0x7f0b0213);
                if (home != null && search != null) {
                    boolean down = event.getAction() == android.view.KeyEvent.ACTION_DOWN;
                    int key = event.getKeyCode();
                    if (search.hasFocus() && (key == android.view.KeyEvent.KEYCODE_DPAD_UP ||
                            (key == android.view.KeyEvent.KEYCODE_TAB && event.isShiftPressed()))) {
                        if (down) home.requestFocus();
                        return true;
                    }
                    if (home.hasFocus()) {
                        if (key == android.view.KeyEvent.KEYCODE_DPAD_UP ||
                                (key == android.view.KeyEvent.KEYCODE_TAB && event.isShiftPressed())) return true;
                        if (key == android.view.KeyEvent.KEYCODE_DPAD_DOWN ||
                                key == android.view.KeyEvent.KEYCODE_TAB) {
                            if (down) search.requestFocus();
                            return true;
                        }
                        if (key == android.view.KeyEvent.KEYCODE_DPAD_CENTER ||
                                key == android.view.KeyEvent.KEYCODE_ENTER ||
                                key == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER ||
                                key == android.view.KeyEvent.KEYCODE_SPACE) {
                            if (down) {
                                if (event.getRepeatCount() == 0) {
                                    homeKey = key;
                                    homeDevice = event.getDeviceId();
                                    homeDownTime = event.getDownTime();
                                }
                            } else {
                                // Hub navigation runs on key-down. Its asynchronous
                                // close can restore Home focus before key-up arrives.
                                // Only a press that began here may reopen the Hub.
                                boolean matched = homeKey == key &&
                                    homeDevice == event.getDeviceId() &&
                                    homeDownTime == event.getDownTime();
                                homeKey = -1;
                                if (matched && !event.isCanceled()) home.performClick();
                            }
                            return true;
                        }
                        if (key == android.view.KeyEvent.KEYCODE_DPAD_RIGHT && down) search.requestFocus();
                    }
                }
            }
            try { return method.invoke(delegate, args); }
            catch (java.lang.reflect.InvocationTargetException error) { throw error.getCause(); }
        }
    }

    private static void installHubLogo(Activity host) {
        ViewGroup logo = host.findViewById(0x7f0b026a);
        if (logo == null || logo.findViewWithTag(TAG + "_LOGO") != null) return;
        try (InputStream in = host.getAssets().open("arvio-native/hub-logo.webp")) {
            android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(in);
            if (bitmap == null) throw new IOException("Unreadable Hub logo");
            android.widget.ImageView image = new android.widget.ImageView(host);
            image.setTag(TAG + "_LOGO");
            image.setContentDescription("Extreme Hub");
            image.setImageBitmap(bitmap);
            image.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            ViewGroup.LayoutParams params = logo.getChildAt(0).getLayoutParams();
            float density = host.getResources().getDisplayMetrics().density;
            params.width = Math.round(64 * density);
            params.height = Math.round(48 * density);
            for (int i = 0; i < logo.getChildCount(); i++) {
                View letter = logo.getChildAt(i);
                // Native expand/collapse restores letter visibility, so remove
                // the drawable as well. Preserve the original binding views.
                if (letter instanceof android.widget.ImageView)
                    ((android.widget.ImageView) letter).setImageDrawable(null);
                letter.setVisibility(View.GONE);
            }
            logo.addView(image, params);
            android.widget.ImageView compact = new android.widget.ImageView(host);
            compact.setTag(TAG + "_ICON");
            compact.setContentDescription("Extreme Hub");
            // The upper part of the existing Hub asset is its X symbol.
            compact.setImageBitmap(android.graphics.Bitmap.createBitmap(bitmap, 0, 0,
                bitmap.getWidth(), Math.round(bitmap.getHeight() * 0.58f)));
            compact.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            int size = Math.round(24 * density);
            logo.addView(compact, new ViewGroup.LayoutParams(size, size));
        } catch (IOException error) {
            android.util.Log.e(TAG, "Hub logo unavailable", error);
        }
    }

    @SuppressWarnings("deprecation")
    private static void playerFullscreen(Activity host) {
        host.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams p = host.getWindow().getAttributes();
            p.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            host.getWindow().setAttributes(p);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            host.getWindow().setDecorFitsSystemWindows(false);
            android.view.WindowInsetsController controller = host.getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(android.view.WindowInsets.Type.systemBars());
            }
        } else {
            host.getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN |
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }

    private static synchronized void prepare(Activity host) throws Exception {
        if (uiLoader != null) return;
        String expected;
        try (InputStream in = host.getAssets().open("arvio-native/sha256.txt")) {
            expected = new String(readAll(in), java.nio.charset.StandardCharsets.US_ASCII).trim();
        }
        if (!expected.matches("[0-9a-f]{64}")) throw new IOException("Invalid embedded APK digest");
        File directory = new File(host.getCodeCacheDir(), "arvio-native/" + expected);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create code directory");
        uiApk = new File(directory, "arvio-ui.apk");
        if (!uiApk.isFile()) {
            File pending = new File(directory, "arvio-ui.pending");
            try (FileOutputStream out = new FileOutputStream(pending);
                 InputStream in = host.getAssets().open("arvio-native/arvio-ui.apk")) {
                // Android 14+ requires dynamically loaded code to be read-only.
                if (!pending.setReadOnly()) throw new IOException("Cannot mark code read-only");
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            }
            if (!expected.equals(digest(pending))) throw new IOException("Embedded APK digest mismatch");
            if (!pending.renameTo(uiApk)) throw new IOException("Cannot finalize code file");
        }
        if (!expected.equals(digest(uiApk))) throw new IOException("Cached APK digest mismatch");
        File libs = new File(directory, "lib");
        if (!libs.isDirectory() && !libs.mkdirs()) throw new IOException("Cannot create native library directory");
        try (ZipFile zip = new ZipFile(uiApk)) {
            for (String abi : Build.SUPPORTED_ABIS) {
                String prefix = "lib/" + abi + "/";
                boolean found = false;
                java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (!entry.getName().startsWith(prefix) || !entry.getName().endsWith(".so")) continue;
                    String name = entry.getName().substring(prefix.length());
                    if (name.contains("/")) throw new IOException("Unexpected native library path");
                    found = true;
                    File target = new File(libs, name);
                    if (target.isFile()) continue;
                    try (InputStream in = zip.getInputStream(entry); FileOutputStream out = new FileOutputStream(target)) {
                        if (!target.setReadOnly()) throw new IOException("Cannot mark native library read-only");
                        byte[] buffer = new byte[65536];
                        int n;
                        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                    }
                }
                if (found) break;
            }
        }
        ApplicationInfo info = new ApplicationInfo(host.getApplicationInfo());
        info.sourceDir = uiApk.getAbsolutePath();
        info.publicSourceDir = uiApk.getAbsolutePath();
        info.splitSourceDirs = null;
        info.splitPublicSourceDirs = null;
        android.content.pm.PackageInfo embeddedInfo =
            host.getPackageManager().getPackageArchiveInfo(uiApk.getAbsolutePath(), 0);
        if (embeddedInfo == null) throw new IOException("Cannot read embedded package");
        info.packageName = embeddedInfo.packageName;
        uiResources = host.getPackageManager().getResourcesForApplication(info);
        uiLoader = new UiClassLoader(uiApk.getAbsolutePath(), directory.getAbsolutePath(),
            libs.getAbsolutePath(), host.getClassLoader());
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
        return out.toByteArray();
    }

    private static String digest(File file) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) != -1) hash.update(buffer, 0, n);
        }
        StringBuilder result = new StringBuilder();
        for (byte value : hash.digest()) result.append(String.format("%02x", value & 255));
        return result.toString();
    }

    private static final class UiClassLoader extends DexClassLoader {
        UiClassLoader(String apk, String optimized, String libs, ClassLoader parent) {
            super(apk, optimized, libs, parent);
        }
        @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("android.")
                || name.startsWith("dalvik.") || name.startsWith("org.w3c.") || name.startsWith("org.xml.")
                || name.startsWith("org.json.") || name.startsWith("sun.") || name.startsWith("jdk.")) {
                return super.loadClass(name, resolve);
            }
            // Android does not expose the desktop JVM's getClassLoadingLock.
            synchronized (this) {
                Class<?> type = findLoadedClass(name);
                if (type == null) {
                    try { type = findClass(name); }
                    catch (ClassNotFoundException missing) { type = super.loadClass(name, false); }
                }
                if (resolve) resolveClass(type);
                return type;
            }
        }
    }
}
