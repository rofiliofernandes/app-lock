package app.latchkey.applock;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/** Decides when an app needs its PIN. No Android classes, so it can be unit tested. */
final class LockEngine {
    /** Relock delay meaning "stay open until the screen turns off". */
    static final long UNTIL_SCREEN_OFF = Long.MAX_VALUE;
    private static final long ACTIVE = -1;
    /** After the lock screen is dismissed, time allowed for the launcher to report itself. */
    private static final long SETTLE_MS = 1500;
    /** Apps drop out for an instant while the lock screen covers a split screen. That is not leaving. */
    private static final long BLINK_MS = 500;

    private Set<String> locked = Collections.emptySet();
    private long relockDelay;
    /** Delays for apps that do not follow the general one. */
    private Map<String, Long> ownDelays = Collections.emptyMap();
    /** Unlocked apps: ACTIVE while in front, otherwise the time they were left. */
    private final Map<String, Long> sessions = new HashMap<>();
    private String current;
    /** Apps on screen right now: two or more in split screen. */
    private final Set<String> visible = new HashSet<>();
    private long quietUntil;
    private long dismissedStamp;

    synchronized void configure(Set<String> lockedApps, long relockDelayMs, Map<String, Long> ownDelaysMs) {
        locked = new HashSet<>(lockedApps);
        relockDelay = relockDelayMs;
        ownDelays = new HashMap<>(ownDelaysMs);
    }

    private long delayFor(String pkg) {
        Long own = ownDelays.get(pkg);
        return own == null ? relockDelay : own;
    }

    /**
     * An app came on screen.
     * @param home  whether it is the home screen, which leaves no room for other apps
     * @param stamp event time on the system's own event clock
     * @param now   monotonic time
     */
    synchronized void foreground(String pkg, boolean home, long stamp, long now) {
        if (stamp > dismissedStamp) quietUntil = 0;
        if (home) visible.clear();
        visible.add(pkg);
        for (Iterator<Map.Entry<String, Long>> i = sessions.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<String, Long> s = i.next();
            if (s.getValue() != ACTIVE || visible.contains(s.getKey())) continue;
            if (home && delayFor(s.getKey()) == 0) i.remove(); // clearly left, not just covered
            else s.setValue(now);
        }
        current = pkg;
        if (sessions.containsKey(pkg)) {
            if (wouldLock(pkg, now)) sessions.remove(pkg);
            else sessions.put(pkg, ACTIVE);
        }
    }

    /** An app went off screen, or something opened over it. */
    synchronized void paused(String pkg) {
        visible.remove(pkg);
    }

    synchronized boolean onScreen(String pkg) {
        return visible.contains(pkg) || pkg.equals(current);
    }

    /** The app that must be covered right now, or null. */
    synchronized String needsLock(long now) {
        if (current != null && visible.contains(current) && mustLock(current)) return current;
        for (String pkg : visible) if (mustLock(pkg)) return pkg;
        // Covered by the lock screen, or its report is late. After a dismissal, give the launcher a moment.
        return current != null && mustLock(current) && now >= quietUntil ? current : null;
    }

    private boolean mustLock(String pkg) { return locked.contains(pkg) && !isActive(pkg); }

    /** Whether opening this app now would need a PIN. */
    synchronized boolean wouldLock(String pkg, long now) {
        if (!locked.contains(pkg)) return false;
        Long s = sessions.get(pkg);
        return s == null || (s != ACTIVE && now - s > Math.max(delayFor(pkg), BLINK_MS));
    }

    synchronized String current() { return current; }

    synchronized void unlocked(String pkg) {
        current = pkg;
        sessions.put(pkg, ACTIVE);
    }

    /** The person left the lock screen without unlocking. */
    synchronized void dismissed(long stamp, long now) {
        dismissedStamp = stamp;
        quietUntil = now + SETTLE_MS;
    }

    /** Starts from nothing: what happened while nobody was watching is unknown. */
    synchronized void reset() {
        sessions.clear();
        visible.clear();
        current = null;
        quietUntil = 0;
    }

    /** Forgets every unlock, so each locked app asks again. */
    synchronized void lockAll() {
        sessions.clear();
    }

    /** How many locked apps would open right now without asking. */
    synchronized int openCount(long now) {
        int n = 0;
        for (String pkg : locked) if (!wouldLock(pkg, now)) n++;
        return n;
    }

    private boolean isActive(String pkg) {
        Long s = sessions.get(pkg);
        return s != null && s == ACTIVE;
    }
}
