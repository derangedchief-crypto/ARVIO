package com.arvio.mergeproof;

/** Keeps the verified v3 host hook unchanged. */
public final class HomeOverlay {
    public static void show(android.app.Activity activity) {
        NativeArvioLoader.show(activity);
    }
}
