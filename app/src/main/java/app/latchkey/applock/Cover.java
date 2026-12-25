package app.latchkey.applock;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;

/**
 * An opaque window drawn over everything. It appears much faster than an activity can start,
 * and hides the locked app until LockActivity is on screen.
 */
final class Cover {
    /** Safety limit, in case the lock screen never arrives. */
    private static final long LIMIT_MS = 4000;

    private final Context context;
    private final WindowManager windows;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LinearLayout view;
    private final ImageView icon;
    private boolean attached;
    volatile String pkg;

    private final Runnable remove = new Runnable() {
        @Override public void run() {
            main.removeCallbacks(this);
            pkg = null;
            if (!attached) return;
            attached = false;
            try {
                windows.removeViewImmediate(view);
            } catch (RuntimeException e) {
                Log.w("AppLock", "Cover was already gone", e);
            }
        }
    };

    Cover(Context c) {
        context = c;
        windows = c.getSystemService(WindowManager.class);
        view = new LinearLayout(c);
        view.setGravity(Gravity.CENTER);
        view.setBackgroundColor(c.getColor(R.color.ink));
        icon = new ImageView(c);
        view.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 64), Ui.dp(c, 64)));
    }

    void show(final String target) {
        Runnable r = new Runnable() {
            @Override public void run() {
                if (LockActivity.ready(target)) return;
                boolean same = attached && target.equals(pkg);
                pkg = target;
                main.removeCallbacks(remove);
                main.postDelayed(remove, LIMIT_MS);
                if (!attached) attach();
                if (!same) setIcon(target);
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) r.run(); else main.postAtFrontOfQueue(r);
    }

    void hide() { main.post(remove); }

    private void attach() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.OPAQUE);
        p.windowAnimations = 0;
        if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= 30 ? 3 : 1;
        try {
            windows.addView(view, p);
            attached = true;
        } catch (RuntimeException e) { // permission was just removed
            Log.w("AppLock", "Could not show the cover", e);
        }
    }

    private void setIcon(String target) {
        try {
            icon.setImageDrawable(context.getPackageManager().getApplicationIcon(target));
        } catch (PackageManager.NameNotFoundException e) {
            icon.setImageDrawable(null);
        }
    }
}
