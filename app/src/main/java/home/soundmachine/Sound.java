package home.soundmachine;

import java.util.function.Supplier;

/** The available sounds, in the order they are shown. Saved by ordinal, so add new ones last. */
enum Sound {
    WHITE(R.string.white, R.drawable.ic_white, 0xFFDDE6F4, 0xFF6F88AD, .69f, Voices.White::new),
    PINK(R.string.pink, R.drawable.ic_pink, 0xFFF4B6C6, 0xFFA4506F, .52f, Voices.Pink::new),
    BROWN(R.string.brown, R.drawable.ic_brown, 0xFFE3AE80, 0xFF86502F, 1f, Voices.Brown::new),
    FAN(R.string.fan, R.drawable.ic_fan, 0xFFAFD8E4, 0xFF3C7489, .85f, Voices.Fan::new),
    RAIN(R.string.rain, R.drawable.ic_rain, 0xFF8DBBF2, 0xFF2B569E, .87f, Voices.Rain::new),
    STORM(R.string.storm, R.drawable.ic_storm, 0xFFB3AEF2, 0xFF47429A, 1.5f, Voices.Storm::new),
    OCEAN(R.string.ocean, R.drawable.ic_ocean, 0xFF79D9D3, 0xFF1A7484, 1.45f, Voices.Ocean::new),
    STREAM(R.string.stream, R.drawable.ic_stream, 0xFF97E2B5, 0xFF2A8060, 1.8f, Voices.Stream::new),
    WIND(R.string.wind, R.drawable.ic_wind, 0xFFC9DACB, 0xFF577F76, 1.4f, Voices.Wind::new),
    CRICKETS(
            R.string.crickets,
            R.drawable.ic_crickets,
            0xFFD9E283,
            0xFF657F33,
            2.85f,
            Voices.Crickets::new),
    HEARTBEAT(
            R.string.heartbeat,
            R.drawable.ic_heartbeat,
            0xFFF6A296,
            0xFFA63747,
            1.15f,
            Voices.Heartbeat::new),
    SHUSH(R.string.shush, R.drawable.ic_shush, 0xFFF7D592, 0xFFA87538, .78f, Voices.Shush::new);

    final int label;
    final int icon;
    final int lightColor;
    final int deepColor;

    /** Evens out the loudness between sounds. */
    final float gain;

    private final Supplier<Voice> factory;

    Sound(int label, int icon, int lightColor, int deepColor, float gain, Supplier<Voice> factory) {
        this.label = label;
        this.icon = icon;
        this.lightColor = lightColor;
        this.deepColor = deepColor;
        this.gain = gain;
        this.factory = factory;
    }

    Voice createVoice() {
        return factory.get();
    }
}
