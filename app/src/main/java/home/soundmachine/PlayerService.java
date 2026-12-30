package home.soundmachine;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.text.format.DateFormat;

/**
 * Plays the current sound and owns the playback state.
 *
 * <p>Runs as a media foreground service with a wake lock, which is what lets it play all night with
 * the screen off. The state is static so that the widget can read it when the service isn't
 * running.
 */
public final class PlayerService extends Service {
    static final AudioAttributes AUDIO_ATTRIBUTES =
            new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build();

    /** Timer options in minutes, where 0 is off. */
    static final int[] TIMER_OPTIONS = {0, 30, 60, 120, 480, 720};

    private static final String CHANNEL_ID = "playing";
    private static final int NOTIFICATION_ID = 1;
    private static final String ACTION_NEXT_TIMER = "timer";

    private static final String KEY_SOUND = "sound";
    private static final String KEY_TIMER = "minutes";
    private static final String KEY_PLAYING = "playing";
    private static final String KEY_END_TIME = "endAt";

    private static final int BLOCK_FRAMES = 2048;
    private static final int BUFFER_BLOCKS = 5;
    private static final int TIMER_FADE_MS = 30_000;
    private static final float FADE_IN_STEP = 1.2f / Voice.SAMPLE_RATE;
    private static final float FADE_OUT_STEP = 1.6f / Voice.SAMPLE_RATE;
    private static final float CROSSFADE_STEP = 1.2f / Voice.SAMPLE_RATE;

    private static final Object THREAD_LOCK = new Object();

    private static PlayerService instance;
    private static Runnable stateListener;
    private static int timerMinutes;
    private static volatile Sound sound = Sound.WHITE;
    private static volatile boolean playing;
    private static volatile float level;
    private static volatile float volume = 1;
    private static volatile AudioTrack audioTrack;

    /** When the timer runs out, in {@link SystemClock#elapsedRealtime} time, or 0 for never. */
    private static volatile long endTime;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private MediaSession mediaSession;
    private PowerManager.WakeLock wakeLock;
    private AudioFocusRequest focusRequest;
    private Thread audioThread;
    private Sound coverSound;
    private Bitmap cover;

    /** Set while another app briefly needs the speaker. */
    private volatile boolean interrupted;

    static Sound sound() {
        return sound;
    }

    static boolean isPlaying() {
        return playing;
    }

    /** Current loudness from 0 to 1, for the backdrop animation. */
    static float level() {
        return level;
    }

    static int timerMinutes() {
        return timerMinutes;
    }

    static void setStateListener(Runnable listener) {
        stateListener = listener;
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("player", MODE_PRIVATE);
    }

    /** Restores the last sound and timer, unless the service is already running. */
    static void loadState(Context context) {
        if (instance != null) {
            return;
        }
        SharedPreferences preferences = preferences(context);
        sound = Sound.values()[preferences.getInt(KEY_SOUND, 0)];
        timerMinutes = preferences.getInt(KEY_TIMER, 0);
    }

    private static void saveState(Context context) {
        preferences(context)
                .edit()
                .putInt(KEY_SOUND, sound.ordinal())
                .putInt(KEY_TIMER, timerMinutes)
                .putBoolean(KEY_PLAYING, playing)
                .putLong(KEY_END_TIME, endTime)
                .apply();
    }

    static void play(Context context, Sound newSound) {
        sound = newSound;
        if (!playing) {
            playing = true;
            restartTimer();
        }
        saveState(context);
        context.startForegroundService(new Intent(context, PlayerService.class));
    }

    static void stop() {
        playing = false;
        if (instance != null) {
            instance.onPlaybackStopped();
        }
    }

    static void toggle(Context context) {
        if (playing) {
            stop();
        } else {
            play(context, sound);
        }
    }

    /** Moves to another sound without starting playback. */
    private static void skip(Context context, int offset) {
        Sound[] sounds = Sound.values();
        Sound next = sounds[Math.floorMod(sound.ordinal() + offset, sounds.length)];
        if (playing) {
            play(context, next);
        } else {
            sound = next;
            saveState(context);
            notifyStateChanged(context);
        }
    }

    static void setTimer(Context context, int minutes) {
        timerMinutes = minutes;
        restartTimer();
        saveState(context);
        notifyStateChanged(context);
    }

    static void nextTimer(Context context) {
        int current = 0;
        for (int i = 0; i < TIMER_OPTIONS.length; i++) {
            if (TIMER_OPTIONS[i] == timerMinutes) {
                current = i;
            }
        }
        setTimer(context, TIMER_OPTIONS[(current + 1) % TIMER_OPTIONS.length]);
    }

    private static void restartTimer() {
        endTime = timerMinutes == 0 ? 0 : SystemClock.elapsedRealtime() + timerMinutes * 60_000L;
    }

    /** Sets the gain applied on top of the system volume. */
    static void setVolume(float newVolume) {
        volume = newVolume;
        AudioTrack track = audioTrack;
        if (track != null) {
            track.setVolume(newVolume);
        }
    }

    static String timerLabel(Context context, int minutes) {
        if (minutes == 0) {
            return context.getString(R.string.timer_off);
        }
        return minutes < 60
                ? context.getString(R.string.timer_minutes, minutes)
                : context.getString(R.string.timer_hours, minutes / 60);
    }

    static String statusText(Context context) {
        if (!playing) {
            return timerMinutes == 0
                    ? context.getString(R.string.status_ready)
                    : context.getString(
                            R.string.status_ready_timer, timerLabel(context, timerMinutes));
        }
        if (endTime == 0) {
            return context.getString(R.string.status_playing);
        }
        long end = System.currentTimeMillis() + endTime - SystemClock.elapsedRealtime();
        String time = DateFormat.getTimeFormat(context).format(end);
        return context.getString(R.string.status_stops_at, time);
    }

    private static void notifyStateChanged(Context context) {
        if (instance != null) {
            instance.updateSession();
        }
        if (stateListener != null) {
            stateListener.run();
        }
        Widget.updateAll(context);
    }

    @Override
    public void onCreate() {
        instance = this;

        wakeLock =
                getSystemService(PowerManager.class)
                        .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SoundMachine:playing");
        wakeLock.setReferenceCounted(false);

        getSystemService(NotificationManager.class)
                .createNotificationChannel(
                        new NotificationChannel(
                                CHANNEL_ID,
                                getString(R.string.notification_channel),
                                NotificationManager.IMPORTANCE_LOW));

        focusRequest =
                new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(AUDIO_ATTRIBUTES)
                        // Stops the system from turning the sound down for every notification.
                        .setWillPauseWhenDucked(true)
                        .setOnAudioFocusChangeListener(this::onAudioFocusChange, mainHandler)
                        .build();

        mediaSession = new MediaSession(this, "SoundMachine");
        mediaSession.setCallback(
                new MediaSession.Callback() {
                    @Override
                    public void onPlay() {
                        play(PlayerService.this, sound);
                    }

                    @Override
                    public void onPause() {
                        PlayerService.stop();
                    }

                    @Override
                    public void onStop() {
                        PlayerService.stop();
                    }

                    @Override
                    public void onSkipToNext() {
                        skip(PlayerService.this, 1);
                    }

                    @Override
                    public void onSkipToPrevious() {
                        skip(PlayerService.this, -1);
                    }

                    @Override
                    public void onCustomAction(String action, Bundle extras) {
                        nextTimer(PlayerService.this);
                    }
                });
    }

    @Override
    @SuppressLint("WakelockTimeout") // Released by the audio thread when playback ends.
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            // The system restarted the service after killing the process.
            restoreAfterRestart();
            if (!playing) {
                notifyStateChanged(this);
                return START_STICKY;
            }
        }

        try {
            startForeground(
                    NOTIFICATION_ID,
                    buildNotification(),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        } catch (IllegalStateException e) {
            // Not allowed to start from the background.
            playing = false;
            stopSelf();
            return START_NOT_STICKY;
        }

        if (!playing) {
            // Stopped again before the service was up.
            onPlaybackStopped();
            return START_STICKY;
        }

        interrupted = false;
        getSystemService(AudioManager.class).requestAudioFocus(focusRequest);
        mediaSession.setActive(true);
        wakeLock.acquire();
        notifyStateChanged(this);
        synchronized (THREAD_LOCK) {
            if (audioThread == null) {
                audioThread = new Thread(this::renderAudio, "audio");
                audioThread.start();
            }
        }
        return START_STICKY;
    }

    private void restoreAfterRestart() {
        SharedPreferences preferences = preferences(this);
        sound = Sound.values()[preferences.getInt(KEY_SOUND, 0)];
        timerMinutes = preferences.getInt(KEY_TIMER, 0);
        endTime = preferences.getLong(KEY_END_TIME, 0);
        boolean expired = endTime != 0 && endTime <= SystemClock.elapsedRealtime();
        playing = preferences.getBoolean(KEY_PLAYING, false) && !expired;
    }

    /** Pauses for calls and alarms, but plays on through short sounds like notifications. */
    private void onAudioFocusChange(int change) {
        if (change == AudioManager.AUDIOFOCUS_LOSS) {
            stop();
        } else {
            interrupted = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT;
        }
    }

    private void onPlaybackStopped() {
        saveState(this);
        getSystemService(AudioManager.class).abandonAudioFocusRequest(focusRequest);
        notifyStateChanged(this);
        // Keeps the notification, so playback can be resumed from the lock screen.
        stopForeground(STOP_FOREGROUND_DETACH);
    }

    @SuppressLint("NotificationPermission") // Media notifications are exempt.
    private void updateSession() {
        if (coverSound != sound) {
            coverSound = sound;
            cover = Artwork.cover(sound);
        }
        mediaSession.setMetadata(
                new MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, getString(sound.label))
                        .putString(MediaMetadata.METADATA_KEY_ARTIST, statusText(this))
                        .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
                        .build());

        String timer = getString(R.string.timer_action, timerLabel(this, timerMinutes));
        mediaSession.setPlaybackState(
                new PlaybackState.Builder()
                        .setActions(
                                PlaybackState.ACTION_PLAY
                                        | PlaybackState.ACTION_PAUSE
                                        | PlaybackState.ACTION_PLAY_PAUSE
                                        | PlaybackState.ACTION_STOP
                                        | PlaybackState.ACTION_SKIP_TO_NEXT
                                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                        .addCustomAction(ACTION_NEXT_TIMER, timer, R.drawable.ic_timer)
                        .setState(
                                playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                                PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                                playing ? 1 : 0)
                        .build());

        getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, buildNotification());
    }

    private Notification buildNotification() {
        Intent openApp = new Intent(this, MainActivity.class);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_volume)
                .setContentTitle(getString(sound.label))
                .setContentText(statusText(this))
                .setContentIntent(
                        PendingIntent.getActivity(this, 0, openApp, PendingIntent.FLAG_IMMUTABLE))
                .setOngoing(playing)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setStyle(
                        new Notification.MediaStyle()
                                .setMediaSession(mediaSession.getSessionToken()))
                .build();
    }

    /** Audio thread. Runs until playback has stopped and faded out. */
    private void renderAudio() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO);
        float[] block = new float[BLOCK_FRAMES * 2];
        AudioTrack track = null;
        Sound current = sound;
        Voice voice = current.createVoice();
        Voice previousVoice = null;
        float previousGain = 0;
        float crossfade = 1;
        float fade = 0;

        while (true) {
            long remaining =
                    endTime == 0 ? Long.MAX_VALUE : endTime - SystemClock.elapsedRealtime();
            if (playing && remaining <= 0) {
                playing = false;
                mainHandler.post(this::onPlaybackStopped);
            }
            synchronized (THREAD_LOCK) {
                if (!playing && fade == 0) {
                    audioThread = null;
                    wakeLock.release();
                    break;
                }
            }

            if (sound != current && previousVoice == null) {
                previousVoice = voice;
                previousGain = current.gain;
                current = sound;
                voice = current.createVoice();
                crossfade = 0;
            }

            float targetFade =
                    !playing || interrupted ? 0 : Math.min(1, remaining / (float) TIMER_FADE_MS);
            float sumOfSquares = 0;
            for (int i = 0; i < block.length; i += 2) {
                voice.next();
                float left = voice.left * current.gain;
                float right = voice.right * current.gain;

                if (previousVoice != null) {
                    previousVoice.next();
                    crossfade = Math.min(1, crossfade + CROSSFADE_STEP);
                    float in = (float) Math.sqrt(crossfade);
                    float out = (float) Math.sqrt(1 - crossfade) * previousGain;
                    left = left * in + previousVoice.left * out;
                    right = right * in + previousVoice.right * out;
                    if (crossfade == 1) {
                        previousVoice = null;
                    }
                }

                fade += Math.max(-FADE_OUT_STEP, Math.min(FADE_IN_STEP, targetFade - fade));
                block[i] = limit(left * fade);
                block[i + 1] = limit(right * fade);
                sumOfSquares += left * left * fade;
            }
            float loudness = (float) Math.sqrt(sumOfSquares / BLOCK_FRAMES);
            level += (Math.min(1, 2.6f * loudness) - level) * .12f;

            if (track == null) {
                track = openAudioTrack();
                audioTrack = track;
            }
            if (track == null) {
                SystemClock.sleep(200);
            } else if (track.write(block, 0, block.length, AudioTrack.WRITE_BLOCKING) < 0) {
                // The output device went away. Reopen on the next block.
                track.release();
                track = null;
                audioTrack = null;
            }
        }

        level = 0;
        audioTrack = null;
        if (track != null) {
            track.release();
        }
    }

    /** Soft limiter for the occasional peak above 0.8. */
    private static float limit(float x) {
        float magnitude = Math.abs(x);
        if (magnitude <= .8f) {
            return x;
        }
        return Math.signum(x) * (.8f + .2f * (float) Math.tanh((magnitude - .8f) * 5));
    }

    /** Returns null if the audio system isn't available right now. */
    private static AudioTrack openAudioTrack() {
        int channels = AudioFormat.CHANNEL_OUT_STEREO;
        int encoding = AudioFormat.ENCODING_PCM_FLOAT;
        int minBufferSize = AudioTrack.getMinBufferSize(Voice.SAMPLE_RATE, channels, encoding);
        int blockSize = BLOCK_FRAMES * 2 * Float.BYTES;
        AudioTrack track = null;
        try {
            track =
                    new AudioTrack.Builder()
                            .setAudioAttributes(AUDIO_ATTRIBUTES)
                            .setAudioFormat(
                                    new AudioFormat.Builder()
                                            .setSampleRate(Voice.SAMPLE_RATE)
                                            .setEncoding(encoding)
                                            .setChannelMask(channels)
                                            .build())
                            .setBufferSizeInBytes(
                                    Math.max(2 * minBufferSize, BUFFER_BLOCKS * blockSize))
                            .build();
            track.setVolume(volume);
            track.play();
            return track;
        } catch (RuntimeException e) {
            if (track != null) {
                track.release();
            }
            return null;
        }
    }

    @Override
    public void onDestroy() {
        playing = false;
        instance = null;
        mediaSession.release();
        getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
        notifyStateChanged(this);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
