package io.github.codemastervy.arcvolume;

/** Sizes and positions of the badge. Plain arithmetic with no Android classes, so it can be tested anywhere. */
final class Placement {
    private Placement() {
    }

    static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Badge size in pixels for a size in dp at the given scale. */
    static int sizePx(int sizeDp, int scalePercent, float density) {
        return Math.round(sizeDp * density * scalePercent / 100f);
    }

    /** Left edge of a badge whose right edge is {@code rightDp} from the right screen edge, kept on screen. */
    static int left(int screenWidth, int badgeWidth, float density, int rightDp) {
        return clamp(screenWidth - Math.round(rightDp * density) - badgeWidth, 0, screenWidth - badgeWidth);
    }

    /** Top edge of a badge {@code topDp} below the vertical screen center, kept on screen. */
    static int top(int screenHeight, int badgeHeight, float density, int topDp) {
        return clamp(screenHeight / 2 + Math.round(topDp * density), 0, screenHeight - badgeHeight);
    }

    /** Distance in dp for one arrow event; holding the key speeds up. */
    static int moveDistance(int repeats) {
        if (repeats < 3) return 1;
        if (repeats < 10) return 2;
        if (repeats < 20) return 4;
        return 8;
    }
}
