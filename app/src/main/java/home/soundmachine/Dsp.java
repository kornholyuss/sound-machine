package home.soundmachine;

/** Signal processing blocks shared by the voices. */
final class Dsp {
    private static final int SINE_SIZE = 4096;
    private static final float[] SINE = new float[SINE_SIZE];

    static {
        for (int i = 0; i < SINE_SIZE; i++) {
            SINE[i] = (float) Math.sin(i * Math.PI / (SINE_SIZE / 2));
        }
    }

    private Dsp() {}

    /** Table lookup sine. The phase is in turns, not radians. */
    static float sine(float turns) {
        return SINE[(int) (turns * SINE_SIZE) & (SINE_SIZE - 1)];
    }

    static float smoothstep(float x) {
        x = Math.max(0, Math.min(1, x));
        return x * x * (3 - 2 * x);
    }

    /** One-pole low-pass, 6 dB per octave. */
    static final class LowPass {
        private final float coefficient;
        private float state;

        LowPass(float hz) {
            coefficient = 1 - (float) Math.exp(-2 * Math.PI * hz / Voice.SAMPLE_RATE);
        }

        float next(float x) {
            state += coefficient * (x - state);
            return state;
        }
    }

    /** One-pole high-pass, 6 dB per octave. */
    static final class HighPass {
        private final LowPass lowPass;

        HighPass(float hz) {
            lowPass = new LowPass(hz);
        }

        float next(float x) {
            return x - lowPass.next(x);
        }
    }

    /** Turns white noise pink, 3 dB per octave (Paul Kellet's economy filter). */
    static final class PinkFilter {
        private float b0;
        private float b1;
        private float b2;

        float next(float white) {
            b0 = .99765f * b0 + white * .0990460f;
            b1 = .963f * b1 + white * .2965164f;
            b2 = .57f * b2 + white * 1.0526913f;
            return (b0 + b1 + b2 + white * .1848f) * .3f;
        }
    }

    /** State variable filter (Andrew Simper's topology) that is safe to retune while running. */
    static final class StateVariableFilter {
        float low;
        float band;

        private float a1;
        private float a2;
        private float a3;
        private float state1;
        private float state2;

        StateVariableFilter(float hz, float q) {
            tune(hz, q);
        }

        void tune(float hz, float q) {
            float g = (float) Math.tan(Math.PI * hz / Voice.SAMPLE_RATE);
            a1 = 1 / (1 + g * (g + 1 / q));
            a2 = g * a1;
            a3 = g * a2;
        }

        void next(float x) {
            float v3 = x - state2;
            band = a1 * state1 + a2 * v3;
            low = state2 + a2 * state1 + a3 * v3;
            state1 = 2 * band - state1;
            state2 = 2 * low - state2;
        }
    }

    /** A pool of short decaying sine tones, used for raindrops and bubbles. */
    static final class Drops {
        private static final int SIZE = 64;
        private static final float SILENCE = 1e-4f;

        float left;
        float right;

        private final float[] volume = new float[SIZE];
        private final float[] decay = new float[SIZE];
        private final float[] phase = new float[SIZE];
        private final float[] step = new float[SIZE];
        private final float[] bend = new float[SIZE];
        private final float[] pan = new float[SIZE];
        private int last;

        /** Starts a tone, replacing the oldest one. The pitch climbs by {@code rise} per second. */
        void add(float hz, float seconds, float rise, float volume, float pan) {
            last = (last + 1) % SIZE;
            this.volume[last] = volume;
            this.pan[last] = pan;
            decay[last] = (float) Math.exp(-1 / (seconds * Voice.SAMPLE_RATE));
            phase[last] = 0;
            step[last] = hz / Voice.SAMPLE_RATE;
            bend[last] = 1 + rise / Voice.SAMPLE_RATE;
        }

        void next() {
            left = 0;
            right = 0;
            for (int i = 0; i < SIZE; i++) {
                if (volume[i] < SILENCE) {
                    continue;
                }
                float sample = volume[i] * sine(phase[i]);
                left += sample * (1 - pan[i]);
                right += sample * pan[i];
                volume[i] *= decay[i];
                step[i] *= bend[i];
                phase[i] += step[i];
            }
        }
    }
}
