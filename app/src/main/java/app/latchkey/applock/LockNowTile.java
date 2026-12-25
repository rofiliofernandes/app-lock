package app.latchkey.applock;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** The "Lock now" button in Quick Settings. It can only lock, so anyone may tap it. */
public class LockNowTile extends TileService {
    @Override public void onStartListening() {
        if (!protecting()) {
            draw(false, "Protection is off");
            return;
        }
        int n = GuardService.ENGINE.openCount(SystemClock.elapsedRealtime());
        draw(n > 0, n == 0 ? "All locked" : n == 1 ? "1 app open" : n + " apps open");
    }

    @Override public void onClick() {
        if (!protecting()) {
            openAppLock();
            return;
        }
        GuardService.lockNow(this);
        draw(false, "All locked");
    }

    private boolean protecting() {
        Prefs p = new Prefs(this);
        return p.enabled() && p.hasPin() && Perms.required(this);
    }

    private void openAppLock() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 3, i, PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(i);
        }
    }

    private void draw(boolean someOpen, String note) {
        Tile t = getQsTile();
        if (t == null) return;
        t.setState(someOpen ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        if (Build.VERSION.SDK_INT >= 29) t.setSubtitle(note);
        t.updateTile();
    }
}
