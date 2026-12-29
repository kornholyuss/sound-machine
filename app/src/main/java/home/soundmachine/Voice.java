package home.soundmachine;

import static home.soundmachine.Dsp.smoothstep;

/** A stereo sound generator. Every call to {@link #next} computes one more sample. */
abstract class Voice {
    static final int SAMPLE_RATE = 48_000;

    /** How often, in samples, filters are retuned. */
    static final int CONTROL_INTERVAL = 64;

    float left;
    float right;

    private int seed = (int) System.nanoTime() | 1;

    abstract void next();

    /** White noise between -1 and 1 (xorshift). */
    final float noise() {
        seed ^= seed << 13;
        seed ^= seed >>> 17;
        seed ^= seed << 5;
        return seed * 4.6566e-10f;
    }

    final float random(float min, float max) {
        return min + (max - min) * (noise() * .5f + .5f);
    }

    /** Returns true {@code perSecond} times a second on average. */
    final boolean chance(float perSecond) {
        return noise() * .5f + .5f < perSecond / SAMPLE_RATE;
    }

    /** Moves smoothly between random values from 0 to 1. */
    final class Drift {
        private final float minSeconds;
        private final float maxSeconds;
        private float from = random(0, 1);
        private float to = random(0, 1);
        private float position;
        private float step;

        Drift(float minSeconds, float maxSeconds) {
            this.minSeconds = minSeconds;
            this.maxSeconds = maxSeconds;
            step = randomStep();
        }

        float next() {
            position += step;
            if (position >= 1) {
                from = to;
                to = random(0, 1);
                position = 0;
                step = randomStep();
            }
            return from + (to - from) * smoothstep(position);
        }

        private float randomStep() {
            return 1 / (SAMPLE_RATE * random(minSeconds, maxSeconds));
        }
    }
}
