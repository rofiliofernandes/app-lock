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

    @Test public void locksOnlyChosenApps() {
        LockEngine e = engine(0);
        e.foreground(HOME, 1, 1);
        assertNull(e.needsLock(1));
        e.foreground(CHAT, 2, 2);
        assertEquals(CHAT, e.needsLock(2));
    }

    @Test public void unlockLastsWhileInFrontAndRelocksOnReturn() {
        LockEngine e = engine(0);
        e.foreground(CHAT, 1, 1);
        e.unlocked(CHAT);
        e.foreground(CHAT, 2, 2); // resumes after the PIN screen, or moves between its own screens
        assertNull(e.needsLock(9_999_999));
        e.foreground(HOME, 3, 3);
        e.foreground(CHAT, 4, 4);
        assertEquals(CHAT, e.needsLock(4));
    }

    @Test public void unlockingOneAppDoesNotOpenAnother() {
        LockEngine e = engine(LockEngine.UNTIL_SCREEN_OFF);
        e.foreground(CHAT, 1, 1);
        e.unlocked(CHAT);
        e.foreground(BANK, 2, 2);
        assertEquals(BANK, e.needsLock(2));
    }

    @Test public void relockDelay() {
        LockEngine e = engine(15_000);
        e.foreground(CHAT, 1, 0);
        e.unlocked(CHAT);
        e.foreground(HOME, 2, 1000);
        e.foreground(CHAT, 3, 16_000);
        assertNull(e.needsLock(16_000));
        e.foreground(HOME, 4, 20_000);
        e.foreground(CHAT, 5, 35_001);
        assertEquals(CHAT, e.needsLock(35_001));
    }

    @Test public void appsCanHaveTheirOwnDelay() {
        LockEngine e = new LockEngine();
        e.configure(new HashSet<>(Arrays.asList(CHAT, BANK)), 0, java.util.Collections.singletonMap(CHAT, 60_000L));
        e.foreground(CHAT, 1, 0);
        e.unlocked(CHAT);
        e.foreground(BANK, 2, 1000);
        e.unlocked(BANK);
        e.foreground(CHAT, 3, 61_000);
        assertNull(e.needsLock(61_000));       // its own minute has not passed
        e.foreground(BANK, 4, 61_001);
        assertEquals(BANK, e.needsLock(61_001)); // follows the general rule: at once
        e.foreground(CHAT, 5, 121_002);
        assertEquals(CHAT, e.needsLock(121_002));
    }

    @Test public void screenOffRelocksEvenTheAppInFront() {
        LockEngine e = engine(LockEngine.UNTIL_SCREEN_OFF);
        e.foreground(CHAT, 1, 1);
        e.unlocked(CHAT);
        e.foreground(HOME, 2, 2);
        e.foreground(CHAT, 3, 999_999_999L);
        assertNull(e.needsLock(999_999_999L));
        e.lockAll();
        assertEquals(CHAT, e.needsLock(999_999_999L));
    }

    @Test public void lockNowClosesEveryOpenApp() {
        LockEngine e = engine(LockEngine.UNTIL_SCREEN_OFF);
        assertEquals(0, e.openCount(0));
        e.foreground(CHAT, 1, 1);
        e.unlocked(CHAT);
        e.foreground(BANK, 2, 2);
        e.unlocked(BANK);
        assertEquals(2, e.openCount(3));
        e.lockAll();
        assertEquals(0, e.openCount(4));
        assertEquals(BANK, e.needsLock(4));    // the open app is covered at once
        e.foreground(CHAT, 5, 5);
        assertEquals(CHAT, e.needsLock(5));
    }

    @Test public void leavingThePinScreenDoesNotBounceBackButReopeningLocks() {
        LockEngine e = engine(0);
        e.foreground(CHAT, 100, 100);
        e.dismissed(200, 200);
        assertNull(e.needsLock(300));          // launcher has not reported yet
        e.foreground(CHAT, 150, 310);          // late report from before the dismissal
        assertNull(e.needsLock(320));
        e.foreground(CHAT, 400, 420);          // really reopened
        assertEquals(CHAT, e.needsLock(420));
    }

    @Test public void dismissalFailsSafe() {
        LockEngine e = engine(0);
        e.foreground(CHAT, 100, 100);
        e.dismissed(200, 200);
        assertEquals(CHAT, e.needsLock(1701)); // still in front: lock again
    }

    @Test public void wouldLockFollowsTheRelockDelay() {
        LockEngine e = engine(15_000);
        assertTrue(e.wouldLock(CHAT, 0));
        assertFalse(e.wouldLock(HOME, 0));
        e.foreground(CHAT, 1, 0);
        e.unlocked(CHAT);
        assertFalse(e.wouldLock(CHAT, 1));
        e.foreground(HOME, 2, 1000);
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
