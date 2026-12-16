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
        loading.setBackgroundColor(Color.rgb(18, 22, 31));
        loading.setClickable(true);
        TextView label = new TextView(host);
        label.setText("Loading ARVIO…");
        label.setTextColor(Color.WHITE);
        label.setTextSize(24);
        loading.addView(label);
        Button openTv = new Button(host);
        openTv.setText("TV");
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
                        decor.removeView(loading);
                        android.util.Log.i(TAG, "Source-built native ARVIO view attached");
                    } catch (Throwable error) {
                        label.setText("ARVIO could not start. TV is available below.");
                        android.util.Log.e(TAG, "Native ARVIO attach failed", error);
                    }
                    }
                });
            } catch (Throwable error) {
                android.util.Log.e(TAG, "Native ARVIO loading failed", error);
                host.runOnUiThread(new Runnable() {
                    @Override public void run() {
                        label.setText("ARVIO could not load. TV is available below.");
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
        if (host.isFinishing() || host.isDestroyed() || decor.findViewWithTag(TAG + "_HOME") != null) return;
        Button home = new Button(new android.view.ContextThemeWrapper(
            host, android.R.style.Theme_Material_NoActionBar));
        home.setTag(TAG + "_HOME");
        home.setText("Home");
        home.setContentDescription("Home");
        home.setTextColor(Color.WHITE);
        home.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(35, 40, 52)));
        int margin = Math.round(12 * host.getResources().getDisplayMetrics().density);
        FrameLayout.LayoutParams position = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END);
        position.setMargins(margin, margin, margin, margin);
        home.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
            decor.removeView(home);
            openHome(host);
            }
        });
        decor.addView(home, position);
        // Do not steal focus from the TV guide/player or intercept Back.
        android.util.Log.i(TAG, "Home return control added");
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
