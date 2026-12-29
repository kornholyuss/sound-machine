package home.soundmachine;

import static home.soundmachine.Dsp.sine;
import static home.soundmachine.Dsp.smoothstep;

import home.soundmachine.Dsp.Drops;
import home.soundmachine.Dsp.HighPass;
import home.soundmachine.Dsp.LowPass;
import home.soundmachine.Dsp.PinkFilter;
import home.soundmachine.Dsp.StateVariableFilter;

/** The generators behind each {@link Sound}. */
final class Voices {
    private Voices() {}

    /** Two gentle low-pass stages that take the hiss out of a noise. */
    private static final class Rolloff {
        private final LowPass lowPass1;
        private final LowPass lowPass2;

        Rolloff(float hz1, float hz2) {
            lowPass1 = new LowPass(hz1);
            lowPass2 = new LowPass(hz2);
        }

        float next(float x) {
            return lowPass2.next(lowPass1.next(x));
        }
    }

    /** White noise with the top end rolled off. Unfiltered, it is harsh on phone speakers. */
    static final class White extends Voice {
        private final Rolloff rolloffLeft = new Rolloff(1500, 5000);
        private final Rolloff rolloffRight = new Rolloff(1500, 5000);

        @Override
        void next() {
            left = rolloffLeft.next(noise());
            right = rolloffRight.next(noise());
        }
    }

    static final class Pink extends Voice {
        private final PinkFilter pinkLeft = new PinkFilter();
        private final PinkFilter pinkRight = new PinkFilter();
        private final Rolloff rolloffLeft = new Rolloff(3000, 5000);
        private final Rolloff rolloffRight = new Rolloff(3000, 5000);

        @Override
        void next() {
            left = rolloffLeft.next(pinkLeft.next(noise()));
            right = rolloffRight.next(pinkRight.next(noise()));
        }
    }

    /** Brown noise, flat below 110 Hz because phone speakers can't reproduce anything lower. */
    static final class Brown extends Voice {
        private final LowPass lowPassLeft = new LowPass(110);
        private final LowPass lowPassRight = new LowPass(110);
        private final HighPass highPassLeft = new HighPass(25);
        private final HighPass highPassRight = new HighPass(25);

        @Override
        void next() {
            left = 6 * highPassLeft.next(lowPassLeft.next(noise()));
            right = 6 * highPassRight.next(lowPassRight.next(noise()));
        }
    }

    /** Band-limited noise over a motor hum. */
    static final class Fan extends Voice {
        private static final class Airflow {
            private final PinkFilter pink = new PinkFilter();
            private final LowPass lowPass1 = new LowPass(1100);
            private final LowPass lowPass2 = new LowPass(1800);
            private final HighPass highPass = new HighPass(80);

            float next(float noise) {
                return highPass.next(lowPass2.next(lowPass1.next(pink.next(noise))));
            }
        }

        private final Airflow airLeft = new Airflow();
        private final Airflow airRight = new Airflow();
        private final Drift motorSpeed = new Drift(4, 9);
        private float motorPhase;
        private float bladePhase;

        @Override
        void next() {
            motorPhase += (117 + motorSpeed.next()) / SAMPLE_RATE;
            if (motorPhase >= 1) {
                motorPhase -= 1;
            }
            bladePhase += 5.2f / SAMPLE_RATE;
            if (bladePhase >= 1) {
                bladePhase -= 1;
            }

            float hum =
                    .050f * sine(motorPhase)
                            + .040f * sine(2 * motorPhase)
                            + .018f * sine(3 * motorPhase)
                            + .010f * sine(4 * motorPhase);
            float volume = 1 + .07f * sine(bladePhase);
            left = volume * airLeft.next(noise()) + hum;
            right = volume * airRight.next(noise()) + hum;
        }
    }

    /** Filtered noise for distant rain, with individual drops on top. */
    static final class Rain extends Voice {
        private static final class Wash {
            private final PinkFilter pink = new PinkFilter();
            private final HighPass highPass = new HighPass(260);
            private final LowPass lowPass = new LowPass(3500);

            float next(float noise) {
                return lowPass.next(highPass.next(pink.next(noise)));
            }
        }

        private final Wash washLeft = new Wash();
        private final Wash washRight = new Wash();
        private final Drift intensity = new Drift(3, 8);
        private final Drops drops = new Drops();

        @Override
        void next() {
            left = washLeft.next(noise());
            right = washRight.next(noise());
            float volume = .34f + .14f * intensity.next();

            if (chance(420)) {
                float size = random(0, 1);
                drops.add(
                        random(1300, 4600),
                        random(.0015f, .005f),
                        0,
                        .60f * size * size * size,
                        random(.1f, .9f));
            }
            if (chance(38)) {
                float size = random(0, 1);
                drops.add(
                        random(450, 1500),
                        random(.005f, .016f),
                        6,
                        .34f * size * size,
                        random(.1f, .9f));
            }
            drops.next();

            left = volume * left + drops.left;
            right = volume * right + drops.right;
        }
    }

    /** Rain with distant thunder. The rumble fades in slowly so that it never startles. */
    static final class Storm extends Voice {
        private final Rain rain = new Rain();
        private final StateVariableFilter rumbleLeft = new StateVariableFilter(300, .7f);
        private final StateVariableFilter rumbleRight = new StateVariableFilter(300, .7f);
        private final Drift roll = new Drift(.10f, .40f);
        private final Drift pan = new Drift(1, 3);
        private float time = -random(5, 9);
        private float strength = 1;
        private int samples;

        @Override
        void next() {
            rain.next();

            time += 1f / SAMPLE_RATE;
            float volume = 0;
            if (time > 0) {
                if (samples++ % CONTROL_INTERVAL == 0) {
                    float cutoff = 130 + 420 * (float) Math.exp(-time / 1.6f);
                    rumbleLeft.tune(cutoff, .7f);
                    rumbleRight.tune(cutoff, .7f);
                }
                float envelope = smoothstep(time / .7f) * (float) Math.exp(-time / 2.4f);
                volume = strength * 7.5f * envelope * (.25f + .75f * roll.next());
                if (time > 14) {
                    time = -random(12, 34);
                    strength = random(.45f, 1);
                }
            }

            rumbleLeft.next(noise());
            rumbleRight.next(noise());
            float side = pan.next();
            left = .55f * rain.left + volume * rumbleLeft.low * (.7f + .3f * side);
            right = .55f * rain.right + volume * rumbleRight.low * (1 - .3f * side);
        }
    }

    /** Three overlapping waves, each with its own timing, over a low rumble. */
    static final class Ocean extends Voice {
        /** Point in a wave, from 0 to 1, where it breaks. */
        private static final float CREST = .34f;

        private final class Wave {
            private final StateVariableFilter waterLeft = new StateVariableFilter(300, .6f);
            private final StateVariableFilter waterRight = new StateVariableFilter(300, .6f);
            private final HighPass foamLeft = new HighPass(2500);
            private final HighPass foamRight = new HighPass(2500);
            private float position;
            private float step;
            private float size;
            private float side;
            private float swell;
            private float foam;
            private int samples;

            Wave(float start) {
                restart();
                position = start;
            }

            private void restart() {
                position = 0;
                step = 1 / (SAMPLE_RATE * random(9, 14));
                size = random(.6f, 1);
                side = random(.25f, .75f);
            }

            private void shape() {
                float past = position - CREST;
                if (past < 0) {
                    swell = smoothstep(position / CREST);
                    foam = 0;
                } else {
                    swell =
                            (float) Math.exp(-past * 4.5f)
                                    * (1 - smoothstep((position - .8f) / .2f));
                    foam = smoothstep(past / .12f) * (1 - smoothstep((position - .5f) / .5f));
                }
                float cutoff = 260 + 2900 * swell * swell;
                waterLeft.tune(cutoff, .6f);
                waterRight.tune(cutoff, .6f);
            }

            /** Adds this wave to the output. */
            void mix() {
                position += step;
                if (position >= 1) {
                    restart();
                }
                if (samples++ % CONTROL_INTERVAL == 0) {
                    shape();
                }

                float noiseLeft = noise();
                float noiseRight = noise();
                waterLeft.next(noiseLeft);
                waterRight.next(noiseRight);
                float waterVolume = size * swell;
                float foamVolume = size * foam * .10f;
                float pan = side + .3f * (position - .5f);
                left +=
                        (waterVolume * waterLeft.low + foamVolume * foamLeft.next(noiseLeft))
                                * (1.2f - pan);
                right +=
                        (waterVolume * waterRight.low + foamVolume * foamRight.next(noiseRight))
                                * (.2f + pan);
            }
        }

        private final Wave[] waves = {new Wave(.12f), new Wave(.45f), new Wave(.78f)};
        private final LowPass rumbleLeft = new LowPass(180);
        private final LowPass rumbleRight = new LowPass(180);

        @Override
        void next() {
            left = 0;
            right = 0;
            for (Wave wave : waves) {
                wave.mix();
            }
            left += .7f * rumbleLeft.next(noise());
            right += .7f * rumbleRight.next(noise());
        }
    }

    /** Rising bubble tones over running water. */
    static final class Stream extends Voice {
        private final Drops bubbles = new Drops();
        private final StateVariableFilter waterLeft = new StateVariableFilter(900, .5f);
        private final StateVariableFilter waterRight = new StateVariableFilter(900, .5f);
        private final Drift flow = new Drift(.25f, 1.2f);
        private final Drift pan = new Drift(1, 4);

        @Override
        void next() {
            float rate = flow.next();
            if (chance(45 + 90 * rate)) {
                float size = random(0, 1);
                float hz = 380 * (float) Math.pow(2, random(0, 2.6f));
                bubbles.add(
                        hz,
                        random(.010f, .034f) * (float) Math.sqrt(700 / hz),
                        random(3, 16),
                        .42f * size * size * size + .02f,
                        random(.1f, .9f));
            }
            bubbles.next();

            waterLeft.next(noise());
            waterRight.next(noise());
            float volume = .20f + .10f * rate;
            float side = pan.next();
            left = bubbles.left + volume * (.8f + .4f * side) * waterLeft.band;
            right = bubbles.right + volume * (1.2f - .4f * side) * waterRight.band;
        }
    }

    /** Band-passed noise whose pitch and volume follow the gusts, with a faint whistle. */
    static final class Wind extends Voice {
        private final StateVariableFilter gustLeft = new StateVariableFilter(400, 1);
        private final StateVariableFilter gustRight = new StateVariableFilter(400, 1);
        private final StateVariableFilter whistle = new StateVariableFilter(900, 9);
        private final LowPass rumbleLeft = new LowPass(260);
        private final LowPass rumbleRight = new LowPass(260);
        private final Drift gust = new Drift(1.5f, 5);
        private final Drift flutter = new Drift(.2f, .7f);
        private final Drift pan = new Drift(2, 6);
        private float strength;
        private int samples;

        @Override
        void next() {
            float slow = gust.next();
            float fast = flutter.next();
            if (samples++ % CONTROL_INTERVAL == 0) {
                strength = .8f * slow + .2f * fast;
                gustLeft.tune(230 + 520 * strength, 1.1f);
                gustRight.tune(250 + 560 * strength, 1.1f);
                whistle.tune(620 + 620 * strength, 9);
            }

            float noiseLeft = noise();
            float noiseRight = noise();
            float side = pan.next();
            gustLeft.next(noiseLeft);
            gustRight.next(noiseRight);
            whistle.next(noiseLeft + noiseRight);

            float volume = .30f + .85f * strength;
            float tone = .05f * strength * strength * whistle.band;
            left =
                    volume * (.8f + .4f * side) * gustLeft.band
                            + .5f * rumbleLeft.next(noiseLeft)
                            + tone;
            right =
                    volume * (1.2f - .4f * side) * gustRight.band
                            + .5f * rumbleRight.next(noiseRight)
                            + tone;
        }
    }

    /** Five crickets at different distances over quiet night air. */
    static final class Crickets extends Voice {
        private static final float PULSE_SPACING = .034f;
        private static final float PULSE_LENGTH = .022f;

        private final class Cricket {
            private final float hz;
            private final float pan;
            private final float volume;
            private final float interval;
            private float time;
            private float phase;
            private float rest = random(0, .8f);
            private int pulses = 3;

            Cricket(float hz, float pan, float volume, float interval) {
                this.hz = hz;
                this.pan = pan;
                this.volume = volume;
                this.interval = interval;
            }

            /** Adds this cricket to the output. */
            void mix() {
                time += 1f / SAMPLE_RATE;
                phase += hz / SAMPLE_RATE;
                if (phase >= 1) {
                    phase -= 1;
                }

                int pulse = (int) (time / PULSE_SPACING);
                float pulseTime = time - pulse * PULSE_SPACING;
                if (pulse < pulses && pulseTime < PULSE_LENGTH) {
                    float envelope =
                            volume
                                    * (.6f + .4f * pulse / pulses)
                                    * sine(pulseTime / (2 * PULSE_LENGTH));
                    float sample = envelope * sine(phase);
                    left += sample * (1 - pan);
                    right += sample * pan;
                }

                if (time > interval + rest) {
                    time = 0;
                    pulses = random(0, 1) < .3f ? 4 : 3;
                    rest = random(0, 1) < .07f ? random(1.5f, 4) : random(0, .10f);
                }
            }
        }

        private final Cricket[] crickets = {
            new Cricket(2930, .25f, .14f, .62f),
            new Cricket(3100, .75f, .11f, .71f),
            new Cricket(2830, .55f, .06f, .55f),
            new Cricket(3260, .10f, .04f, .83f),
            new Cricket(3020, .90f, .035f, .67f)
        };
        private final PinkFilter pinkLeft = new PinkFilter();
        private final PinkFilter pinkRight = new PinkFilter();
        private final LowPass lowPassLeft = new LowPass(900);
        private final LowPass lowPassRight = new LowPass(900);
        private final Drift breeze = new Drift(3, 8);

        @Override
        void next() {
            left = 0;
            right = 0;
            for (Cricket cricket : crickets) {
                cricket.mix();
            }
            float volume = .10f + .06f * breeze.next();
            left += volume * lowPassLeft.next(pinkLeft.next(noise()));
            right += volume * lowPassRight.next(pinkRight.next(noise()));
        }
    }

    /** A resting heartbeat at 60 bpm: two soft thumps and a muffled whoosh. */
    static final class Heartbeat extends Voice {
        private static final float SECOND_THUMP = .33f;

        private final LowPass whooshLeft = new LowPass(420);
        private final LowPass whooshRight = new LowPass(420);
        private final LowPass thump = new LowPass(900);
        private float time;
        private float phase;
        private float interval = 1;

        private static float envelope(float time, float volume) {
            if (time < 0) {
                return 0;
            }
            return volume * smoothstep(time / .018f) * (float) Math.exp(-time / .075f);
        }

        @Override
        void next() {
            time += 1f / SAMPLE_RATE;
            if (time >= interval) {
                time = 0;
                phase = 0;
                interval = random(.985f, 1.015f);
            }

            boolean first = time < SECOND_THUMP;
            float sinceThump = first ? time : time - SECOND_THUMP;
            float hz = (first ? 98 : 122) + 110 * (float) Math.exp(-sinceThump / .035f);
            phase += hz / SAMPLE_RATE;
            if (phase >= 1) {
                phase -= 1;
            }

            float volume = envelope(time, 1) + envelope(time - SECOND_THUMP, .7f);
            float tone = sine(phase) + .35f * sine(2 * phase);
            float beat = .8f * thump.next((float) Math.tanh(3 * volume * tone));
            float whoosh = .50f + .60f * volume;
            left = beat + whoosh * whooshLeft.next(noise());
            right = beat + whoosh * whooshRight.next(noise());
        }
    }

    /** A repeated "shh" at the pace of slow breathing. */
    static final class Shush extends Voice {
        private final StateVariableFilter breathLeft = new StateVariableFilter(1700, .8f);
        private final StateVariableFilter breathRight = new StateVariableFilter(1700, .8f);
        private final LowPass lowPassLeft = new LowPass(4000);
        private final LowPass lowPassRight = new LowPass(4000);
        private float time;
        private float interval = 1.7f;
        private float strength = 1;
        private float volume;
        private int samples;

        @Override
        void next() {
            time += 1f / SAMPLE_RATE;
            if (time >= interval) {
                time = 0;
                interval = random(1.6f, 1.85f);
                strength = random(.85f, 1);
            }
            if (samples++ % CONTROL_INTERVAL == 0) {
                float envelope = smoothstep(time / .16f) * (1 - smoothstep((time - .55f) / .60f));
                volume = .05f + strength * envelope;
                float center = 1900 - 500 * Math.min(1, time);
                breathLeft.tune(center, .8f);
                breathRight.tune(center, .8f);
            }

            float shared = noise();
            breathLeft.next(shared + .4f * noise());
            breathRight.next(shared + .4f * noise());
            left = volume * lowPassLeft.next(breathLeft.band);
            right = volume * lowPassRight.next(breathRight.band);
        }
    }
}
