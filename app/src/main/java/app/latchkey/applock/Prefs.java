package app.latchkey.applock;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class Prefs {
    /** Screens that can remove or disable App Lock. */
    private static final Set<String> UNINSTALL_ROUTES = new HashSet<>(Arrays.asList(
            "com.android.settings",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller"));

    private static final String OWN_DELAY = "relock:";

    private final SharedPreferences p;

    Prefs(Context c) {
        p = c.getApplicationContext().getSharedPreferences("applock", Context.MODE_PRIVATE);
    }

    boolean hasPin() { return p.contains("pin"); }
    String pinHash() { return p.getString("pin", null); }
    Kind kind() { return Kind.values()[p.getInt("kind", 0)]; }
    void setSecret(Kind kind, String hash) {
        p.edit().putInt("kind", kind.ordinal()).putString("pin", hash).remove("fails").remove("failed_at").apply();
    }

    Set<String> chosenApps() {
        return new HashSet<>(p.getStringSet("apps", Collections.<String>emptySet()));
    }
    void setChosen(String pkg, boolean on) {
        Set<String> s = chosenApps();
        if (on) s.add(pkg); else s.remove(pkg);
        p.edit().putStringSet("apps", s).apply();
    }
    Set<String> effectiveLocks() {
        Set<String> s = chosenApps();
        if (guardUninstall()) s.addAll(UNINSTALL_ROUTES);
        return s;
    }

    boolean enabled() { return p.getBoolean("enabled", true); }
    void setEnabled(boolean v) { p.edit().putBoolean("enabled", v).apply(); }
    boolean fingerprint() { return p.getBoolean("fingerprint", true); }
    void setFingerprint(boolean v) { p.edit().putBoolean("fingerprint", v).apply(); }
    boolean guardUninstall() { return p.getBoolean("guard_uninstall", false); }
    void setGuardUninstall(boolean v) { p.edit().putBoolean("guard_uninstall", v).apply(); }
    boolean askAboutNewApps() { return p.getBoolean("ask_new_apps", true); }
    void setAskAboutNewApps(boolean v) { p.edit().putBoolean("ask_new_apps", v).apply(); }
    /** Apps already offered for locking, or null before the first look at this phone. */
    Set<String> knownApps() {
        Set<String> s = p.getStringSet("known_apps", null);
        return s == null ? null : new HashSet<>(s);
    }
    void setKnownApps(Set<String> apps) { p.edit().putStringSet("known_apps", new HashSet<>(apps)).apply(); }
    long relockDelay() { return p.getLong("relock", 0); }
    void setRelockDelay(long ms) { p.edit().putLong("relock", ms).apply(); }

    /** Relock delays of apps that have their own. */
    Map<String, Long> ownDelays() {
        Map<String, Long> m = new HashMap<>();
        for (Map.Entry<String, ?> e : p.getAll().entrySet()) {
            if (e.getKey().startsWith(OWN_DELAY)) {
                m.put(e.getKey().substring(OWN_DELAY.length()), (Long) e.getValue());
            }
        }
        return m;
    }
    /** @param ms null to follow the general delay again */
    void setOwnDelay(String pkg, Long ms) {
        SharedPreferences.Editor e = p.edit();
        if (ms == null) e.remove(OWN_DELAY + pkg); else e.putLong(OWN_DELAY + pkg, ms);
        e.apply();
    }

    long waitMs() {
        return Throttle.remainingMs(p.getInt("fails", 0), p.getLong("failed_at", 0), SystemClock.elapsedRealtime());
    }
    void recordFailure() {
        synchronized (Prefs.class) {
            // commit, so that killing the app cannot hand out free tries
            p.edit().putInt("fails", p.getInt("fails", 0) + 1)
                    .putLong("failed_at", SystemClock.elapsedRealtime()).commit();
        }
    }
    void clearFailures() { p.edit().remove("fails").remove("failed_at").apply(); }
}
