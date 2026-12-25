package app.latchkey.applock;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.util.Log;
import android.widget.Toast;

/** Hears from Android how an update went. After a success the new version simply starts. */
public class UpdateReceiver extends BroadcastReceiver {
    static final String EXTRA_ASKED = "asked";

    @Override public void onReceive(Context c, Intent i) {
        int status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        boolean asked = i.getBooleanExtra(EXTRA_ASKED, false);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm == null) return;
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (asked) c.startActivity(confirm); else tell(c, confirm);
        } else if (status != PackageInstaller.STATUS_SUCCESS) {
            String why = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            Log.w("AppLock", "Update not installed: " + why);
            if (asked && status != PackageInstaller.STATUS_FAILURE_ABORTED) {
                Toast.makeText(c, "The update could not be installed.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private static void tell(Context c, Intent confirm) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_LOW));
        nm.notify(2, new Notification.Builder(c, "updates")
                .setSmallIcon(R.drawable.ic_keyhole)
                .setContentTitle("App Lock update is ready")
                .setContentText("Tap to install it")
                .setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, 2, confirm,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
                .build());
    }
}
