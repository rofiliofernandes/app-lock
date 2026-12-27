package app.latchkey.applock;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;

/** The screen that covers a locked app. */
public class LockActivity extends Activity {
    static final String EXTRA_PACKAGE = "package";
    /** Package currently covered, or null when this screen is not visible. */
    static volatile String showingFor;
    private static LockActivity visible;

    private LockPad pad;
    private Prefs prefs;
    private Unlocker unlocker;
    private String pkg;
    private boolean done;

    /** True once this screen is up for the package and has focus. Main thread only. */
    static boolean ready(String target) {
        return visible != null && visible.hasWindowFocus() && target.equals(showingFor);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        pad = new LockPad(this);
        setContentView(pad);
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false);
        load(getIntent());
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        String next = i.getStringExtra(EXTRA_PACKAGE);
        setIntent(i);
        if (next == null || !next.equals(pkg) || done) load(i);
        claim();
    }

    private void load(Intent i) {
        if (unlocker != null) unlocker.close();
        pkg = i.getStringExtra(EXTRA_PACKAGE);
        if (pkg == null) { finish(); return; }
        done = false;
        Drawable icon = null;
        String label = "This app";
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            label = info.loadLabel(pm).toString();
            icon = info.loadIcon(pm);
        } catch (PackageManager.NameNotFoundException ignored) {
            // hidden or just removed; the generic icon and name are used
        }
        unlocker = new Unlocker(this, pad, prefs, icon, "Unlock " + label, new Runnable() {
            @Override public void run() { unlock(); }
        });
    }

    @Override protected void onStart() {
        super.onStart();
        claim();
    }

    private void claim() {
        visible = this;
        showingFor = pkg;
        if (hasWindowFocus()) GuardService.uncover();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (!focused) return;
        // Focus follows the first drawn frame, so the cover can go without showing the app.
        GuardService.uncover();
        if (unlocker != null) unlocker.focused();
    }

    private void unlock() {
        if (done || isFinishing()) return;
        done = true;
        unlocker.close();
        GuardService.ENGINE.unlocked(pkg);
        finish();
        overridePendingTransition(0, 0);
    }

    @Override public void onBackPressed() {
        // Going back would reveal the locked app, so go to the home screen instead.
        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @Override protected void onStop() {
        super.onStop();
        if (visible == this) { // a newer lock screen may already have taken over
            visible = null;
            showingFor = null;
        }
        if (unlocker != null) unlocker.close();
        if (done || isChangingConfigurations() || isFinishing()) return;
        boolean phoneLocked = !getSystemService(PowerManager.class).isInteractive()
                || getSystemService(KeyguardManager.class).isKeyguardLocked();
        if (phoneLocked) {
            unlocker.restart(false); // stay in place, ready for when the phone wakes
            return;
        }
        GuardService.lockScreenClosed();
        finish();
    }
}
