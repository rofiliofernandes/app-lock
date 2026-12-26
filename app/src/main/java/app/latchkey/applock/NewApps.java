package app.latchkey.applock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Icon;
import android.net.Uri;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Offers to lock an app that was just installed. */
public class NewApps extends BroadcastReceiver {
    private static final String CHANNEL = "new_apps", LOCK = "app.latchkey.applock.LOCK_NEW_APP";
    private static final int ID = 3;

    /** Android only reports installs to a running app, so GuardService listens for them. */
    static IntentFilter filter() {
        IntentFilter f = new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
        f.addAction(Intent.ACTION_PACKAGE_REMOVED);
        f.addDataScheme("package");
        return f;
    }

    @Override public void onReceive(Context c, Intent i) {
        Uri data = i.getData();
        String pkg = data == null ? null : data.getSchemeSpecificPart();
        if (pkg == null || pkg.equals(c.getPackageName())) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (LOCK.equals(i.getAction())) {
            new Prefs(c).setChosen(pkg, true);
            GuardService.sync(c);
            nm.cancel(pkg, ID);
        } else if (i.getBooleanExtra(Intent.EXTRA_REPLACING, false)) {
            return; // only an update
        } else if (Intent.ACTION_PACKAGE_REMOVED.equals(i.getAction())) {
            nm.cancel(pkg, ID);
        } else if (Intent.ACTION_PACKAGE_ADDED.equals(i.getAction())) {
            Prefs prefs = new Prefs(c);
            if (prefs.askAboutNewApps() && !prefs.chosenApps().contains(pkg)) ask(c, nm, pkg);
        }
    }

    /** The question was answered inside the app. */
    static void dismiss(Context c, String pkg) {
        c.getSystemService(NotificationManager.class).cancel(pkg, ID);
    }

    /** Installed apps that have not been offered yet and are not locked. */
    static Set<String> unanswered(Set<String> installed, Set<String> known, Set<String> locked) {
        Set<String> s = new HashSet<>(installed);
        s.removeAll(known);
        s.removeAll(locked);
        return s;
    }

    private static void ask(Context c, NotificationManager nm, String pkg) {
        PackageManager pm = c.getPackageManager();
        List<ResolveInfo> screens = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg), 0);
        if (screens.isEmpty()) return; // nothing to open, so nothing to lock
        String label = screens.get(0).activityInfo.applicationInfo.loadLabel(pm).toString();

        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "New apps", NotificationManager.IMPORTANCE_DEFAULT));
        Intent lock = new Intent(c, NewApps.class).setAction(LOCK).setData(Uri.fromParts("package", pkg, null));
        PendingIntent yes = PendingIntent.getBroadcast(c, 0, lock, PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(pkg, ID, new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_keyhole)
                .setContentTitle("Lock " + label + " too?")
                .setContentText("You just installed it.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(c, R.drawable.ic_keyhole), "Lock it", yes).build())
                .build());
    }
}
