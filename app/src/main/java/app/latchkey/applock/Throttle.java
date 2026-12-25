package app.latchkey.applock;

/** Wait times after wrong PINs: 5 free tries, then 30 s, doubling up to 1 hour. */
final class Throttle {
    private static final int FREE_TRIES = 5;

    private Throttle() {}

    static long delayMs(int failures) {
        if (failures < FREE_TRIES) return 0;
        return Math.min(3600_000L, 30_000L << Math.min(failures - FREE_TRIES, 10));
    }

    /** @param failedAt uptime of the last failure; larger than now only after a reboot */
    static long remainingMs(int failures, long failedAt, long now) {
        long delay = delayMs(failures);
        if (now < failedAt) return delay;
        return Math.max(0, delay - (now - failedAt));
    }
}
