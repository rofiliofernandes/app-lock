package app.latchkey.applock;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ResolveInfo;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Watches which app is in front and covers locked ones with LockActivity. */
public class GuardService extends Service {
    static final LockEngine ENGINE = new LockEngine();

    private static final String TAG = "AppLock";
    private static final String CHANNEL = "guard";
    /** Checks are quickest while one app gives way to another, and quick on the home screen, where apps get opened. */
    private static final long POLL_SWITCH_MS = 12, POLL_HOME_MS = 35, POLL_MS = 100;
    private static final long SWITCH_MS = 1500;
    private static final long RELAUNCH_MS = 1000;

    /** System pop-ups that appear over an app without the person leaving it. */
    private static final Set<String> POPUPS = new HashSet<>(Arrays.asList(
            "android",
            "com.android.systemui",
            "com.android.intentresolver",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.samsung.android.permissioncontroller",
            "com.samsung.android.biometrics.app.setting"));

    static volatile GuardService running;

    private final NewApps newApps = new NewApps();
    private Cover cover;
    private long switchingUntil;
    private volatile Set<String> launchers = new HashSet<>();
    private HandlerThread thread;
    private Handler handler;
    private UsageStatsManager usage;
    private KeyguardManager keyguard;
    private PowerManager power;
    private boolean paused;
    private int ticks;
    private long lastStamp;
    private int seenAtLastStamp;
    private volatile String launchedFor;
    private long launchedAt;

    /** Applies the current settings and starts or stops the watcher to match. */
    static void sync(Context c) {
        Prefs prefs = new Prefs(c);
        ENGINE.configure(prefs.effectiveLocks(), prefs.relockDelay(), prefs.ownDelays());
        Intent i = new Intent(c, GuardService.class);
        if (prefs.enabled() && prefs.hasPin() && Perms.required(c)) {
            try {
                c.startForegroundService(i);
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not start the watcher", e);
            }
        } else {
            c.stopService(i);
        }
    }

    /** Locks everything again, including the app that is open. */
    static void lockNow(Context c) {
        ENGINE.lockAll();
        GuardService g = running;
        if (g != null) g.handler.post(g.tick); else sync(c);
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            handler.removeCallbacks(this);
            if (!power.isInteractive()) return; // SCREEN_ON starts it again
            try {
                poll();
            } catch (RuntimeException e) {
                Log.w(TAG, "Poll failed", e);
            }
            long next = SystemClock.elapsedRealtime() < switchingUntil ? POLL_SWITCH_MS
                    : launchers.contains(String.valueOf(ENGINE.current())) ? POLL_HOME_MS : POLL_MS;
            handler.postDelayed(this, next);
        }
    };

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                ENGINE.lockAll();
                // Put the lock screen in place now, so the app is not what shows when the phone wakes.
                String pkg = ENGINE.needsLock(SystemClock.elapsedRealtime());
                if (pkg != null && !pkg.equals(LockActivity.showingFor)) openLock(pkg);
            } else {
                handler.post(tick);
            }
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        launchers = launchers(this);
        cover = new Cover(this);
        usage = getSystemService(UsageStatsManager.class);
        keyguard = getSystemService(KeyguardManager.class);
        power = getSystemService(PowerManager.class);
        Prefs prefs = new Prefs(this);
        ENGINE.reset();
        ENGINE.configure(prefs.effectiveLocks(), prefs.relockDelay(), prefs.ownDelays());

        NotificationChannel ch = new NotificationChannel(CHANNEL, "Protection status", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);

        startForeground(1, notification());

        lastStamp = System.currentTimeMillis() - 5 * 60_000;
        thread = new HandlerThread("guard");
        thread.start();
        handler = new Handler(thread.getLooper());
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screen, f);
        registerReceiver(newApps, NewApps.filter());
        running = this;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForeground(1, notification());
        handler.post(tick);
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = null;
        cover.hide();
        unregisterReceiver(screen);
        unregisterReceiver(newApps);
        handler.removeCallbacksAndMessages(null);
        thread.quit();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    static Set<String> launchers(Context c) {
        Set<String> s = new HashSet<>();
        for (ResolveInfo r : c.getPackageManager().queryIntentActivities(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)) {
            s.add(r.activityInfo.packageName);
        }
        s.remove("com.android.settings"); // has a stand-in home screen
        return s;
    }

    /** The lock screen closed without unlocking, so a new one may be needed right away. */
    static void lockScreenClosed() {
        ENGINE.dismissed(System.currentTimeMillis(), SystemClock.elapsedRealtime());
        GuardService g = running;
        if (g != null) g.launchedFor = null;
    }

    /** Takes the quick cover away. */
    static void uncover() {
        GuardService g = running;
        if (g != null) g.cover.hide();
    }

    private void poll() {
        if (ticks++ % 25 == 0) {
            boolean nowPaused = !Perms.required(this);
            if (nowPaused != paused) {
                paused = nowPaused;
                getSystemService(NotificationManager.class).notify(1, notification());
            }
        }
        if (paused) return;
        readEvents();
        if (keyguard.isKeyguardLocked()) return;

        long now = SystemClock.elapsedRealtime();
        String covered = cover.pkg;
        if (covered != null && (!ENGINE.onScreen(covered) || !ENGINE.wouldLock(covered, now))) cover.hide();
        String pkg = ENGINE.needsLock(now);
        if (pkg == null || pkg.equals(LockActivity.showingFor)) return;
        if (!pkg.equals(cover.pkg)) cover.show(pkg); // always hide it, even while a lock screen is on its way
        if (pkg.equals(launchedFor) && now - launchedAt < RELAUNCH_MS) return;
        launchedFor = pkg;
        launchedAt = now;
        openLock(pkg);
    }

    private void openLock(String pkg) {
        startActivity(new Intent(this, LockActivity.class)
                .putExtra(LockActivity.EXTRA_PACKAGE, pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    private void readEvents() {
        long wall = System.currentTimeMillis();
        if (wall < lastStamp) { // the clock was moved back
            lastStamp = wall - 1000;
            seenAtLastStamp = 0;
        }
        UsageEvents events = usage.queryEvents(lastStamp, wall + 1000);
        if (events == null) return;
        UsageEvents.Event e = new UsageEvents.Event();
        // Start from the last event read, not from "now", so events reported late are not missed.
        int skip = seenAtLastStamp;
        while (events.hasNextEvent()) {
            events.getNextEvent(e);
            long t = e.getTimeStamp();
            if (t < lastStamp) continue;
            if (t == lastStamp && skip > 0) { skip--; continue; }
            if (t > lastStamp) { lastStamp = t; seenAtLastStamp = 0; skip = 0; }
            seenAtLastStamp++;
            String pkg = e.getPackageName();
            if (e.getEventType() == UsageEvents.Event.MOVE_TO_BACKGROUND) {
                // The app in front pauses before the next one draws: watch closely for what comes.
                switchingUntil = SystemClock.elapsedRealtime() + SWITCH_MS;
                if (pkg != null) ENGINE.paused(pkg);
            }
            if (e.getEventType() != UsageEvents.Event.MOVE_TO_FOREGROUND) continue;
            if (pkg == null || POPUPS.contains(pkg)) continue;
            if (LockActivity.class.getName().equals(e.getClassName())) continue;
            ENGINE.foreground(pkg, launchers.contains(pkg), t, SystemClock.elapsedRealtime());
        }
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_keyhole)
                .setContentTitle(paused ? "Protection is paused" : "App Lock is on")
                .setContentText(paused ? "A permission was turned off. Tap to fix it." : "Your chosen apps are locked")
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }
}
