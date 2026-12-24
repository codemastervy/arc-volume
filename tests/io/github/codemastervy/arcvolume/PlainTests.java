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
        System.out.println(checks - failed + " of " + checks + " checks passed");
        System.exit(failed == 0 ? 0 : 1);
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
}
