package home.soundmachine;

import android.graphics.Color;

/** Colors shared by the app and the widget. */
final class Palette {
    /** Text and icons on a light surface. */
    static final int DARK = 0xFF10141F;

    /** Text and icons on a dark surface. */
    static final int LIGHT = 0xF2FFFFFF;

    private Palette() {}

    static int blend(int from, int to, float amount) {
        return Color.argb(
                blendChannel(Color.alpha(from), Color.alpha(to), amount),
                blendChannel(Color.red(from), Color.red(to), amount),
                blendChannel(Color.green(from), Color.green(to), amount),
                blendChannel(Color.blue(from), Color.blue(to), amount));
    }

    private static int blendChannel(int from, int to, float amount) {
        return Math.round(from + (to - from) * amount);
    }
}
