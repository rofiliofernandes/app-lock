package app.latchkey.applock;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.os.CancellationSignal;

/** Fingerprint first; the PIN, password or pattern only after three failed tries. */
final class Unlocker {
    private static final int TRIES = 3;

    private final Activity activity;
    private final LockPad pad;
    private final Prefs prefs;
    private final Drawable icon;
    private final String heading;
    private final Runnable success;
    private CancellationSignal prompt;
    private int failed;
    private boolean askOnFocus;
    /** Tells callbacks from a closed prompt apart from the current one. */
    private int round;

    Unlocker(Activity a, LockPad pad, Prefs prefs, Drawable icon, String heading, Runnable success) {
        activity = a;
        this.pad = pad;
        this.prefs = prefs;
        this.icon = icon;
        this.heading = heading;
        this.success = success;
        restart(true);
    }

    /** @param now false when the screen is off, so the prompt waits for focus to return */
    void restart(boolean now) {
        close();
        failed = 0;
        if (prefs.fingerprint() && Biometric.available(activity)) {
            pad.waitForFingerprint(icon, heading, "Unlock with your fingerprint");
            pad.onFingerprint(new Runnable() {
                @Override public void run() { ask(); }
            });
            askOnFocus = true;
            if (now && activity.hasWindowFocus()) focused();
        } else {
            askOnFocus = false;
            pad.onFingerprint(null);
            pad.verify(icon, heading, prefs.kind().ask, prefs, success);
        }
    }

    /** The prompt can only open once the window has focus. */
    void focused() {
        if (!askOnFocus) return;
        askOnFocus = false;
        ask();
    }

    void close() {
        round++;
        if (prompt != null) prompt.cancel();
        prompt = null;
    }

    private void ask() {
        close();
        final int mine = round;
        prompt = Biometric.ask(activity, heading, new Biometric.Result() {
            @Override public void success() {
                if (mine != round) return;
                prefs.clearFailures();
                success.run();
            }

            @Override public void failed() {
                if (mine == round) miss();
            }

            @Override public void error(int code) {
                if (mine != round) return;
                prompt = null;
                if (code == Biometric.CANCELED || code == Biometric.TIMEOUT) return;
                // Closing the prompt counts as a try, so a hurt or wet finger never means being stuck.
                if (code == Biometric.USER_CANCELED || code == Biometric.NEGATIVE_BUTTON) miss();
                else fallBack("Fingerprint is unavailable right now.");
            }
        });
    }

    private void miss() {
        failed++;
        if (failed >= TRIES) {
            fallBack("Fingerprint didn't work " + TRIES + " times.");
        } else {
            int left = TRIES - failed;
            pad.say(left == 1 ? "1 try left" : left + " tries left");
        }
    }

    private void fallBack(String why) {
        close();
        failed = 0;
        pad.verify(icon, heading, why + "\n" + prefs.kind().ask, prefs, success);
    }
}
