package app.latchkey.applock;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** Decides when an app needs its PIN. No Android classes, so it can be unit tested. */
final class LockEngine {
    /** Relock delay meaning "stay open until the screen turns off". */
    static final long UNTIL_SCREEN_OFF = Long.MAX_VALUE;
    private static final long ACTIVE = -1;
    /** After the lock screen is dismissed, time allowed for the launcher to report itself. */
    private static final long SETTLE_MS = 1500;

    private Set<String> locked = Collections.emptySet();
    private long relockDelay;
    /** Delays for apps that do not follow the general one. */
    private Map<String, Long> ownDelays = Collections.emptyMap();
    /** Unlocked apps: ACTIVE while in front, otherwise the time they were left. */
    private final Map<String, Long> sessions = new HashMap<>();
    private String current;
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
     * An app came to the front.
     * @param stamp event time on the system's own event clock
     * @param now   monotonic time
     */
    synchronized void foreground(String pkg, long stamp, long now) {
        if (stamp > dismissedStamp) quietUntil = 0;
        if (pkg.equals(current)) return;
        if (current != null && isActive(current)) {
            if (delayFor(current) == 0) sessions.remove(current);
            else sessions.put(current, now);
        }
        current = pkg;
        Long left = sessions.get(pkg);
        if (left != null && left != ACTIVE) {
            if (now - left <= delayFor(pkg)) sessions.put(pkg, ACTIVE);
            else sessions.remove(pkg);
        }
    }

    /** The app that must be covered right now, or null. */
    synchronized String needsLock(long now) {
        if (current == null || !locked.contains(current) || isActive(current)) return null;
        return now < quietUntil ? null : current;
    }

    /** Whether opening this app now would need a PIN. */
    synchronized boolean wouldLock(String pkg, long now) {
        if (!locked.contains(pkg)) return false;
        Long s = sessions.get(pkg);
        return s == null || (s != ACTIVE && now - s > delayFor(pkg));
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
