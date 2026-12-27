package app.latchkey.applock;

import static org.junit.Assert.*;

import java.util.Arrays;
import java.util.HashSet;
import org.junit.Test;

public class LogicTest {
    private static final String CHAT = "chat", BANK = "bank", HOME = "launcher";

    private static LockEngine engine(long delay) {
        LockEngine e = new LockEngine();
        e.configure(new HashSet<>(Arrays.asList(CHAT, BANK)), delay,
                java.util.Collections.<String, Long>emptyMap());
        return e;
    }

    /** One app gives way to another, as Android reports it. */
    private static void open(LockEngine e, String pkg, long stamp, long now) {
        if (e.current() != null) e.paused(e.current());
        e.foreground(pkg, pkg.equals(HOME), stamp, now);
    }

    @Test public void locksOnlyChosenApps() {
        LockEngine e = engine(0);
        open(e, HOME, 1, 1);
        assertNull(e.needsLock(1));
        open(e, CHAT, 2, 2);
        assertEquals(CHAT, e.needsLock(2));
    }

    @Test public void unlockLastsWhileInFrontAndRelocksOnReturn() {
        LockEngine e = engine(0);
        open(e, CHAT, 1, 1);
        e.unlocked(CHAT);
        open(e, CHAT, 2, 2); // resumes after the PIN screen, or moves between its own screens
        assertNull(e.needsLock(9_999_999));
        open(e, HOME, 3, 3);
        open(e, CHAT, 4, 1000);
        assertEquals(CHAT, e.needsLock(1000));
    }

    @Test public void unlockingOneAppDoesNotOpenAnother() {
        LockEngine e = engine(LockEngine.UNTIL_SCREEN_OFF);
        open(e, CHAT, 1, 1);
        e.unlocked(CHAT);
        open(e, BANK, 2, 2);
        assertEquals(BANK, e.needsLock(2));
    }

    @Test public void relockDelay() {
        LockEngine e = engine(15_000);
        open(e, CHAT, 1, 0);
        e.unlocked(CHAT);
        open(e, HOME, 2, 1000);
        open(e, CHAT, 3, 16_000);
        assertNull(e.needsLock(16_000));
        open(e, HOME, 4, 20_000);
        open(e, CHAT, 5, 35_001);
        assertEquals(CHAT, e.needsLock(35_001));
    }

    @Test public void appsCanHaveTheirOwnDelay() {
        LockEngine e = new LockEngine();
        e.configure(new HashSet<>(Arrays.asList(CHAT, BANK)), 0, java.util.Collections.singletonMap(CHAT, 60_000L));
        open(e, CHAT, 1, 0);
        e.unlocked(CHAT);
        open(e, BANK, 2, 1000);
        e.unlocked(BANK);
        open(e, CHAT, 3, 61_000);
        assertNull(e.needsLock(61_000));       // its own minute has not passed
        open(e, BANK, 4, 61_600);
        assertEquals(BANK, e.needsLock(61_600)); // follows the general rule: at once
        open(e, CHAT, 5, 121_601);
        assertEquals(CHAT, e.needsLock(121_601));
    }

    @Test public void screenOffRelocksEvenTheAppInFront() {
        LockEngine e = engine(LockEngine.UNTIL_SCREEN_OFF);
        open(e, CHAT, 1, 1);
        e.unlocked(CHAT);
        open(e, HOME, 2, 2);
        open(e, CHAT, 3, 999_999_999L);
        assertNull(e.needsLock(999_999_999L));
        e.lockAll();
        assertEquals(CHAT, e.needsLock(999_999_999L));
    }

    @Test public void lockNowClosesEveryOpenApp() {
        LockEngine e = engine(LockEngine.UNTIL_SCREEN_OFF);
        assertEquals(0, e.openCount(0));
        open(e, CHAT, 1, 1);
        e.unlocked(CHAT);
        open(e, BANK, 2, 2);
        e.unlocked(BANK);
        assertEquals(2, e.openCount(3));
        e.lockAll();
        assertEquals(0, e.openCount(4));
        assertEquals(BANK, e.needsLock(4));    // the open app is covered at once
        open(e, CHAT, 5, 5);
        assertEquals(CHAT, e.needsLock(5));
    }

    @Test public void leavingThePinScreenDoesNotBounceBackButReopeningLocks() {
        LockEngine e = engine(0);
        open(e, CHAT, 100, 100);
        e.paused(CHAT);                        // covered by the lock screen
        e.dismissed(200, 200);
        assertNull(e.needsLock(300));          // launcher has not reported yet
        open(e, CHAT, 190, 310);               // it came back, whenever that was reported
        assertEquals(CHAT, e.needsLock(310));
    }

    @Test public void splitScreenLocksEachAppOnce() {
        LockEngine e = engine(0);
        e.foreground(CHAT, false, 1, 0);
        e.foreground("game", false, 2, 1);
        assertEquals(CHAT, e.needsLock(2));    // locked, though the free app came last
        e.foreground(BANK, false, 3, 3);
        assertEquals(BANK, e.needsLock(4));
        for (String pkg : new String[] {BANK, CHAT}) {
            e.paused(CHAT); e.paused(BANK);    // the lock screen covers both
            e.unlocked(pkg);
            e.foreground(CHAT, false, 5, 100);
            e.foreground(BANK, false, 6, 101);
        }
        assertNull(e.needsLock(200));
        e.foreground(HOME, true, 7, 5000);
        assertNull(e.needsLock(5000));
        e.foreground(CHAT, false, 8, 9000);
        assertEquals(CHAT, e.needsLock(9000));
    }

    @Test public void goingHomeLocksWithoutGrace() {
        LockEngine e = engine(0);
        open(e, CHAT, 1, 1);
        e.unlocked(CHAT);
        open(e, HOME, 2, 1000);
        open(e, CHAT, 3, 1100);
        assertEquals(CHAT, e.needsLock(1100));
    }

    @Test public void restartForgetsUnlocks() {
        LockEngine e = engine(LockEngine.UNTIL_SCREEN_OFF);
        open(e, CHAT, 1, 1);
        e.unlocked(CHAT);
        e.reset();
        assertNull(e.needsLock(5000));
        open(e, CHAT, 2, 6000);
        assertEquals(CHAT, e.needsLock(6000));
    }

    @Test public void dismissalFailsSafe() {
        LockEngine e = engine(0);
        open(e, CHAT, 100, 100);
        e.paused(CHAT);
        e.dismissed(200, 200);
        assertEquals(CHAT, e.needsLock(1701)); // still in front: lock again
    }

    @Test public void wouldLockFollowsTheRelockDelay() {
        LockEngine e = engine(15_000);
        assertTrue(e.wouldLock(CHAT, 0));
        assertFalse(e.wouldLock(HOME, 0));
        open(e, CHAT, 1, 0);
        e.unlocked(CHAT);
        assertFalse(e.wouldLock(CHAT, 1));
        open(e, HOME, 2, 1000);
        assertFalse(e.wouldLock(CHAT, 16_000));
        assertTrue(e.wouldLock(CHAT, 16_001));
    }

    @Test public void patternPassesThroughMiddleDots() {
        PatternPath p = new PatternPath();
        p.add(0); p.add(2); p.add(8); p.add(0);
        assertEquals("01258", p.toString());
        p.clear();
        p.add(4); p.add(0); p.add(8); // middle already used
        assertEquals("408", p.toString());
        p.clear();
        p.add(0); p.add(5); // knight's move passes over nothing
        assertEquals("05", p.toString());
    }

    @Test public void suggestsOnlyUnansweredNewApps() {
        java.util.Set<String> installed = new HashSet<>(Arrays.asList(CHAT, BANK, "game", "notes"));
        java.util.Set<String> known = new HashSet<>(Arrays.asList("notes", "removed"));
        java.util.Set<String> locked = new HashSet<>(Arrays.asList(BANK));
        assertEquals(new HashSet<>(Arrays.asList(CHAT, "game")), NewApps.unanswered(installed, known, locked));
    }

    @Test public void releaseTags() {
        assertEquals(104, Release.code("v104"));
        assertEquals(-1, Release.code("1.4"));
        assertEquals(-1, Release.code("v1.4"));
        assertEquals(-1, Release.code(null));
    }

    @Test public void waitTimes() {
        assertEquals(0, Throttle.delayMs(4));
        assertEquals(30_000, Throttle.delayMs(5));
        assertEquals(60_000, Throttle.delayMs(6));
        assertEquals(3_600_000, Throttle.delayMs(500));
        assertEquals(20_000, Throttle.remainingMs(5, 1000, 11_000));
        assertEquals(0, Throttle.remainingMs(5, 1000, 31_000));
        assertEquals(30_000, Throttle.remainingMs(5, 900_000, 5_000)); // reboot does not skip it
    }

    @Test public void pinHash() {
        String h = PinHash.create("4821");
        assertFalse(h.contains("4821"));
        assertTrue(PinHash.matches("4821", h));
        assertFalse(PinHash.matches("4822", h));
        assertFalse(PinHash.matches("4821", null));
        assertNotEquals(h, PinHash.create("4821"));
    }
}
