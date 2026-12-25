package app.latchkey.applock;

import android.app.Activity;
import android.content.Context;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;

final class Biometric {
    private static final int STRONG = 15; // BiometricManager.Authenticators.BIOMETRIC_STRONG
    static final int TIMEOUT = 3, CANCELED = 5, USER_CANCELED = 10, NEGATIVE_BUTTON = 13;

    interface Result {
        void success();
        /** A finger was read but not recognised. The prompt stays open. */
        void failed();
        /** The prompt has closed. */
        void error(int code);
    }

    private Biometric() {}

    static boolean available(Context c) {
        if (Build.VERSION.SDK_INT >= 30) {
            return c.getSystemService(BiometricManager.class).canAuthenticate(STRONG) == BiometricManager.BIOMETRIC_SUCCESS;
        }
        if (Build.VERSION.SDK_INT >= 29) {
            return c.getSystemService(BiometricManager.class).canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS;
        }
        return Build.VERSION.SDK_INT >= 28
                && c.getPackageManager().hasSystemFeature(PackageManager.FEATURE_FINGERPRINT);
    }

    /** @return a signal that closes the prompt */
    static CancellationSignal ask(Activity a, String title, final Result result) {
        BiometricPrompt.Builder b = new BiometricPrompt.Builder(a)
                .setTitle(title)
                .setNegativeButton("Cancel", a.getMainExecutor(), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { result.error(NEGATIVE_BUTTON); }
                });
        if (Build.VERSION.SDK_INT >= 29) b.setConfirmationRequired(false);
        if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(STRONG);
        CancellationSignal cancel = new CancellationSignal();
        b.build().authenticate(cancel, a.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) { result.success(); }
            @Override public void onAuthenticationFailed() { result.failed(); }
            @Override public void onAuthenticationError(int code, CharSequence text) {
                if (code != NEGATIVE_BUTTON) result.error(code); // the button has its own listener
            }
        });
        return cancel;
    }
}
