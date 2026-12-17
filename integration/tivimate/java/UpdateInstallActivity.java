package com.arvio.mergeproof;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Bundle;
import android.widget.Toast;

/** Host-owned installer callback, including sessions created by the old Hub. */
public final class UpdateInstallActivity extends Activity {
    private boolean handled;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        handled = state != null && state.getBoolean("handled");
    }
    @Override public void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent); handled = false;
    }
    @Override public void onPostResume() {
        super.onPostResume();
        getWindow().getDecorView().post(() -> {
            if (isFinishing() || handled) return;
            handled = true;
            Intent result = getIntent();
            if (!(getPackageName()+".INSTALL_COMPLETE").equals(result.getAction())) { finish(); return; }
            int status = result.getIntExtra(PackageInstaller.EXTRA_STATUS, Integer.MIN_VALUE);
            if (!NativeArvioLoader.handleInstallResult(this, result)) {
                if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirmation = result.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirmation != null) startActivity(confirmation);
                } else if (status >= PackageInstaller.STATUS_SUCCESS &&
                           status <= PackageInstaller.STATUS_FAILURE_STORAGE) {
                    if (status != PackageInstaller.STATUS_SUCCESS)
                        Toast.makeText(this, "Update was not installed. You can retry in the Hub.", Toast.LENGTH_LONG).show();
                    startActivity(new Intent().setClassName(getPackageName(), "ar.tvplayer.tv.ui.MainActivity")
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
                }
            }
            finish();
        });
    }
    @Override public void onSaveInstanceState(Bundle out) {
        out.putBoolean("handled", handled); super.onSaveInstanceState(out);
    }
}
