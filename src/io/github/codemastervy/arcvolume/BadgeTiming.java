package io.github.codemastervy.arcvolume;

/**
 * Decides which level the badge shows and when it goes away. Plain arithmetic with no Android
 * classes.
 *
 * Measured on a TCL Smart TV Pro with an HW-B750F. A key press moves the TV's own level at once,
 * and the TV's panel closes 3 s after the last one. The soundbar's reports trail by up to about
 * 0.9 s, so the level then replays part of the run (31, 30, 29, 28, then 30, 29, 28 again). While
 * a key is held the TV's level races ahead in steps of three, but the soundbar moves by one.
 */
final class BadgeTiming {
    /** The TV's panel is cut off, not faded. Closing takes a moment, so the badge starts early. */
    static final long LEAD_MS = 80;
    /** Changes closer together than this belong to one run of presses and their reports. */
    static final long RUN_GAP_MS = 900;

    private static final long SETTLE_MS = 500;
    /** After a held key the soundbar takes longer to start reporting. */
    private static final long SETTLE_RACED_MS = 1200;

    private long changedAt = Long.MIN_VALUE / 2;
    private long hideAt;
    private int shown;
    private int runStart;
    /** Direction of the run: 1 up, -1 down. */
    private int direction;
    /** The TV's level raced ahead of the soundbar in this run. */
    private boolean raced;
    /** The soundbar has reported since the level started racing. */
    private boolean reported;
    /** The last change was a report, so the level it left is the soundbar's. */
    private boolean atReport;

    /** Records a level change. Returns true if the badge should be put on screen. */
    boolean onLevel(int previous, int level, long now, long stayMs) {
        boolean newRun = now - changedAt >= RUN_GAP_MS;
        changedAt = now;
        if (newRun || (level - runStart) * direction < 0) {
            runStart = previous;
            direction = level > previous ? 1 : -1;
            shown = level;
            raced = false;
            reported = false;
            atReport = false;
            stay(now, stayMs);
            return true;
        }
        boolean forward = (level - previous) * direction > 0;
        if (forward && Math.abs(level - previous) > 1) {
            // A held key: the soundbar takes one step from where it is.
            int next = (atReport ? previous : shown) + direction;
            if ((next - shown) * direction > 0) {
                shown = next;
            }
            if (!raced) {
                raced = true;
                reported = false;
            }
            atReport = false;
            stay(now, stayMs);
            return true;
        }
        boolean ahead = (level - shown) * direction > 0;
        if (!forward || !ahead) {
            // A late report. One that is still past the shown level is the truth after a race.
            reported = true;
            atReport = true;
            if (ahead) {
                shown = level;
            }
            stayForReport(now, stayMs);
            return ahead;
        }
        atReport = raced && reported;
        shown = raced && !reported ? shown + direction : level;
        if (raced && reported) {
            stayForReport(now, stayMs);
        } else {
            stay(now, stayMs);
        }
        return true;
    }

    /** How long the level has to be still before {@link #onSettled}. */
    long settleMs() {
        return raced && !reported ? SETTLE_RACED_MS : SETTLE_MS;
    }

    /**
     * The level has been still: it is the soundbar's real one now. Returns true if the badge
     * showed something else and should be put on screen with the real level.
     */
    boolean onSettled(int level, long stayMs) {
        if (level == shown) {
            return false;
        }
        shown = level;
        if (raced) {
            stayForReport(changedAt, stayMs);
        } else {
            // Not a late report after all: the direction was turned back quickly.
            stay(changedAt, stayMs);
        }
        return true;
    }

    /** Shows {@code level} until {@code stayMs} from now, for a change that is not a volume step. */
    void show(int level, long now, long stayMs) {
        shown = level;
        stay(now, stayMs);
    }

    int shown() {
        return shown;
    }

    long hideAt() {
        return hideAt;
    }

    private void stay(long pressedAt, long stayMs) {
        hideAt = pressedAt + stayMs - LEAD_MS;
    }

    /** A report belongs to a press up to {@link #RUN_GAP_MS} earlier, and never shortens the time. */
    private void stayForReport(long now, long stayMs) {
        hideAt = Math.max(hideAt, now - RUN_GAP_MS + stayMs - LEAD_MS);
    }
}
