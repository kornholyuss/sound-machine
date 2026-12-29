package home.soundmachine;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.view.HapticFeedbackConstants;
import android.widget.SeekBar;

import java.util.List;

/**
 * Slider for the media volume.
 *
 * <p>The system volume only has a few steps. The slider sets the step above the chosen position and
 * lowers the player's own gain to cover the rest, so it feels continuous.
 */
@SuppressLint("ViewConstructor")
final class VolumeBar extends SeekBar implements SeekBar.OnSeekBarChangeListener {
    private static final int STREAM = AudioManager.STREAM_MUSIC;
    private static final int MAX = 1000;
    private static final String KEY_STEP = "step";
    private static final String KEY_VOLUME = "volume";

    private final AudioManager audioManager;
    private final int systemSteps;
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable icon;
    private final int[] location = new int[2];
    private final float density = getResources().getDisplayMetrics().density;
    private final BroadcastReceiver volumeReceiver =
            new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    syncWithSystem();
                }
            };

    /** The last system volume set here. Any other value means the volume keys were used. */
    private int systemStep;

    VolumeBar(Context context, Typeface typeface) {
        super(context);
        audioManager = context.getSystemService(AudioManager.class);
        systemSteps = audioManager.getStreamMaxVolume(STREAM);
        icon = context.getDrawable(R.drawable.ic_volume).mutate();
        icon.setTint(Palette.DARK);
        textPaint.setTypeface(typeface);
        textPaint.setTextAlign(Paint.Align.RIGHT);
        textPaint.setTextSize(15 * density);

        setContentDescription(context.getString(R.string.volume));
        setMax(MAX);
        setKeyProgressIncrement(MAX / 20);
        setBackground(null);
        setThumb(null);
        setProgressDrawable(null);
        setSplitTrack(false);

        SharedPreferences preferences = PlayerService.preferences(context);
        systemStep = preferences.getInt(KEY_STEP, -1);
        setProgress(preferences.getInt(KEY_VOLUME, 0));
        setOnSeekBarChangeListener(this);
        syncWithSystem();
        PlayerService.setVolume(gainBelowStep());
    }

    /** Moves the slider if the volume was changed somewhere else. */
    void syncWithSystem() {
        int step = audioManager.getStreamVolume(STREAM);
        if (step == systemStep) {
            return;
        }
        systemStep = step;
        setProgress(Math.round(step * (float) MAX / systemSteps));
        PlayerService.setVolume(1);
        save();
    }

    private int stepFor(int progress) {
        return (int) Math.ceil(progress * (float) systemSteps / MAX - .001f);
    }

    /** Gain that lowers the current system step to the exact position of the slider. */
    @SuppressLint("WrongConstant") // Lint also expects input types here.
    private float gainBelowStep() {
        int step = stepFor(getProgress());
        if (step < 1) {
            return 1;
        }
        List<AudioDeviceInfo> devices =
                audioManager.getAudioDevicesForAttributes(PlayerService.AUDIO_ATTRIBUTES);
        int device =
                devices.isEmpty() ? AudioDeviceInfo.TYPE_BUILTIN_SPEAKER : devices.get(0).getType();
        float stepSizeDb = 10;
        try {
            float stepDb = audioManager.getStreamVolumeDb(STREAM, step, device);
            if (step > 1) {
                stepSizeDb = stepDb - audioManager.getStreamVolumeDb(STREAM, step - 1, device);
            }
        } catch (IllegalArgumentException e) {
            return 1; // Not every output type has a volume curve.
        }
        float stepsBelow = getProgress() * (float) systemSteps / MAX - step;
        return (float) Math.pow(10, stepsBelow * Math.max(0, Math.min(20, stepSizeDb)) / 20);
    }

    private void save() {
        PlayerService.preferences(getContext())
                .edit()
                .putInt(KEY_STEP, systemStep)
                .putInt(KEY_VOLUME, getProgress())
                .apply();
    }

    @Override
    public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
        if (!fromUser) {
            return;
        }
        int step = stepFor(progress);
        if (step != systemStep) {
            systemStep = step;
            audioManager.setStreamVolume(STREAM, step, 0);
        }
        PlayerService.setVolume(gainBelowStep());
        if (progress == 0 || progress == MAX) {
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    @Override
    public void onStartTrackingTouch(SeekBar seekBar) {}

    @Override
    public void onStopTrackingTouch(SeekBar seekBar) {
        save();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getContext()
                .registerReceiver(
                        volumeReceiver,
                        new IntentFilter("android.media.VOLUME_CHANGED_ACTION"),
                        Context.RECEIVER_NOT_EXPORTED);
    }

    @Override
    protected void onDetachedFromWindow() {
        getContext().unregisterReceiver(volumeReceiver);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        setPadding(height / 2, 0, height / 2, 0);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        float filledWidth = height + (width - height) * getProgress() / MAX;
        getLocationInWindow(location);
        GlassRenderer.drawPane(canvas, location, width, height, height / 2, 0);
        GlassRenderer.drawPane(canvas, location, filledWidth, height, height / 2, 1);

        int iconSize = Math.round(24 * density);
        int inset = Math.round((height - iconSize) / 2);
        icon.setBounds(inset, inset, inset + iconSize, inset + iconSize);
        icon.draw(canvas);

        boolean textCovered = filledWidth > width - 24 * density;
        textPaint.setColor(textCovered ? Palette.DARK : Palette.LIGHT);
        String percent = String.valueOf(Math.round(getProgress() * 100f / MAX));
        canvas.drawText(percent, width - 22 * density, height / 2 + 5.4f * density, textPaint);
    }
}
