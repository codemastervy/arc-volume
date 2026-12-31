package io.github.codemastervy.arcvolume;

import java.util.HashSet;
import java.util.Set;

/** Tests for the parts that need no Android device. Run with scripts/test.sh. */
public final class PlainTests {
    private static int failed;
    private static int checks;

    private static void same(String what, Object expected, Object actual) {
        checks++;
        if (!expected.equals(actual)) {
            failed++;
            System.err.println("FAIL " + what + ": expected " + expected + ", got " + actual);
        }
    }

    public static void main(String[] args) {
        defaultSpotIsUnderTheTvPanel();
        theBadgeNeverLeavesTheScreen();
        holdingAnArrowSpeedsUp();
        controls();
        soundOutput();
        badgeLeavesWithTheTvPanel();
        turningBack();
        homeAssistant();
        System.out.println(checks - failed + " of " + checks + " checks passed");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static void homeAssistant() {
        same("body", "{\"level\":14,\"max\":100,\"muted\":false,\"soundbar\":true}", HaWebhook.body(14, 100, false, true));
        same("address", "http://10.0.2.2:8123/api/webhook/x-1", HaWebhook.validUrl(" http://10.0.2.2:8123/api/webhook/x-1\n"));
        for (String bad : new String[] {null, "", "ftp://tv/x", "http://", "http://ha/a b", "http://ha/\"x"}) {
            same("refused: " + bad, true, HaWebhook.validUrl(bad) == null);
        }
        HaWebhook off = new HaWebhook(null, line -> same("sends nothing", "", line));
        off.publish(14, 100, false, true);
        off.close();
    }

    private static void defaultSpotIsUnderTheTvPanel() {
        // a 1920x1080 TV has density 2; the panel is 200 dp high and 41 dp from the right
        int width = Placement.sizePx(VolumeBadgeView.WIDTH_DP, 100, 2f);
        same("width", 88, width);
        same("left", 1920 - 82 - 88, Placement.left(1920, width, 2f, AppSettings.DEFAULT_RIGHT_DP));
        same("top", 540 + 206, Placement.top(1080, 64, 2f, AppSettings.DEFAULT_TOP_DP));
    }

    private static void theBadgeNeverLeavesTheScreen() {
        for (float density : new float[] {1f, 1.33f, 2f, 4f}) {
            for (int scale = AppSettings.MIN_SCALE; scale <= AppSettings.MAX_SCALE; scale += AppSettings.SCALE_STEP) {
                int w = Placement.sizePx(VolumeBadgeView.WIDTH_DP, scale, density);
                int h = Placement.sizePx(VolumeBadgeView.HEIGHT_DP, scale, density);
                for (int dp : new int[] {-5000, -300, 0, 41, 960, 5000}) {
                    int left = Placement.left(1920, w, density, dp);
                    int top = Placement.top(1080, h, density, dp);
                    same("on screen at " + density + " " + scale + " " + dp, true,
                            left >= 0 && left + w <= 1920 && top >= 0 && top + h <= 1080);
                }
            }
        }
    }

    private static void holdingAnArrowSpeedsUp() {
        same("first press", 1, Placement.moveDistance(0));
        int last = 0;
        for (int i = 0; i < 40; i++) {
            same("never slower", true, Placement.moveDistance(i) >= last);
            last = Placement.moveDistance(i);
        }
        same("fastest", 8, last);
    }

    private static void controls() {
        Set<String> ids = new HashSet<>();
        CecTransport cec = new CecTransport(null);
        int supported = 0;
        for (ControlTable.Entry entry : ControlTable.ENTRIES) {
            same("ids are unique: " + entry.id, true, ids.add(entry.id));
            same("known " + entry.id, true, ControlTable.known(entry.id));
            supported += cec.supports(entry.id) ? 1 : 0;
            same("the placeholder claims nothing", false, new IrHaTransport().supports(entry.id));
        }
        same("CEC can only do volume up, down and mute", 3, supported);
        same("unknown id", false, ControlTable.known("format_disk"));
    }

    private static void soundOutput() {
        same("speaker", false, SoundOutput.isArc(2));
        same("HDMI", false, SoundOutput.isArc(9));
        same("ARC", true, SoundOutput.isArc(10));
        same("eARC", true, SoundOutput.isArc(29));
        same("level", "Level 14 of 100", SoundOutput.describe(14, 100, false));
        same("muted", "Muted (level 14)", SoundOutput.describe(14, 100, true));
    }

    /** Level changes logged on the real TV, as {time ms, previous, level, number shown}. */
    private static void badgeLeavesWithTheTvPanel() {
        same("gone 3 s after the press", 26_213L, gone(replay("one press", new int[][] {{23_213, 30, 31, 31}})));

        BadgeTiming two = replay("two quick presses", new int[][] {
                {25_506, 29, 30, 30}, {25_722, 30, 31, 31}, {26_078, 31, 30, 31}, {26_276, 30, 31, 31}});
        same("late reports do not extend it", 28_722L, gone(two));

        BadgeTiming three = replay("three quick presses", new int[][] {
                {26_638, 31, 30, 30}, {26_805, 30, 29, 29}, {26_926, 29, 28, 28},
                {27_436, 28, 30, 28}, {27_638, 30, 29, 28}, {27_738, 29, 28, 28}});
        same("already right", false, three.onSettled(28, 3000));
        same("the slowest reports do not extend it", 29_926L, gone(three));

        replay("a run of presses", new int[][] {
                {45_719, 23, 24, 24}, {46_047, 24, 25, 25}, {46_081, 25, 24, 25}, {46_360, 24, 25, 25},
                {46_440, 25, 24, 25}, {46_742, 24, 25, 25}, {46_940, 25, 26, 26}, {47_567, 26, 27, 27}});

        // The key was held: the TV raced to 9 while the soundbar only got to 19.
        BadgeTiming held = replay("held", new int[][] {
                {36_753, 31, 30, 30}, {37_002, 30, 29, 29}, {37_169, 29, 30, 29}, {37_254, 30, 29, 29},
                {37_442, 29, 28, 28}, {37_710, 28, 27, 27}, {37_922, 27, 26, 26}, {38_183, 26, 25, 25},
                {38_487, 25, 24, 24}, {38_863, 24, 21, 23}, {38_937, 21, 18, 22}, {39_061, 18, 15, 21},
                {39_206, 15, 12, 20}, {39_367, 12, 9, 19}, {39_820, 9, 30, 19}, {39_935, 30, 29, 19},
                {40_121, 29, 28, 19}, {40_319, 28, 27, 19}, {40_469, 27, 26, 19}, {40_674, 26, 25, 19},
                {41_037, 25, 24, 19}, {41_372, 24, 23, 19}, {41_435, 23, 24, 19}, {41_785, 24, 23, 19},
                {41_977, 23, 22, 19}, {42_176, 22, 21, 19}, {42_338, 21, 20, 19}, {42_532, 20, 19, 19}});
        same("already right after the race", false, held.onSettled(19, 3000));
        same("stays while the soundbar catches up", 44_632L, gone(held));

        // Held with the reports arriving in between.
        BadgeTiming mixed = replay("held, mixed", new int[][] {
                {45_711, 18, 17, 17}, {46_124, 17, 14, 16}, {46_202, 14, 17, 16}, {46_326, 17, 14, 16},
                {46_440, 14, 11, 15}, {46_617, 11, 16, 15}, {46_723, 16, 13, 15}, {46_835, 13, 16, 15},
                {47_036, 16, 13, 15}, {47_152, 13, 15, 15}, {47_265, 15, 12, 14}, {47_394, 12, 15, 14},
                {47_578, 15, 12, 14}, {47_738, 12, 14, 14}, {47_849, 14, 11, 13}, {47_983, 11, 14, 13},
                {48_183, 14, 13, 13}, {48_561, 13, 12, 12}});
        same("ends at the soundbar's level", false, mixed.onSettled(12, 3000));
        same("3 s after the last press", 50_849L, gone(mixed));
    }

    private static long gone(BadgeTiming timing) {
        return timing.hideAt() + BadgeTiming.LEAD_MS;
    }

    private static void turningBack() {
        replay("after a pause", new int[][] {{1000, 30, 31, 31}, {2000, 31, 30, 30}});
        BadgeTiming back = replay("at once", new int[][] {{1000, 30, 31, 31}, {1300, 31, 30, 31}});
        same("a real change after all", true, back.onSettled(30, 3000));
        same("shows it", 30, back.shown());
        same("stays for that change", 4300L, gone(back));
        same("only once", false, back.onSettled(30, 3000));
        replay("past the start", new int[][] {{1000, 30, 31, 31}, {1200, 31, 30, 31}, {1400, 30, 29, 29}, {1600, 29, 28, 28}});
    }

    private static BadgeTiming replay(String what, int[][] changes) {
        BadgeTiming timing = new BadgeTiming();
        for (int[] c : changes) {
            timing.onLevel(c[1], c[2], c[0], 3000);
            same(what + " at " + c[0], c[3], timing.shown());
            same(what + " on screen at " + c[0], true, timing.hideAt() > c[0]);
        }
        return timing;
    }
}
