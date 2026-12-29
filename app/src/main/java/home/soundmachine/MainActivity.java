package home.soundmachine;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The app's only screen: sounds, volume, timer and a play button. */
public final class MainActivity extends Activity implements Choreographer.FrameCallback {
    private static final int COLUMNS = 3;

    private final GlassButton[] soundButtons = new GlassButton[Sound.values().length];
    private final GlassButton[] timerButtons = new GlassButton[PlayerService.TIMER_OPTIONS.length];
    private LinearLayout page;
    private TextView title;
    private TextView status;
    private VolumeBar volumeBar;
    private View timerBar;
    private GlassButton playButton;

    private Typeface bold;
    private Typeface extraBold;
    private float density;

    private long lastFrameNanos;
    private float time;
    private float level;
    private float power;
    private final float[] lightColor = new float[3];
    private final float[] deepColor = new float[3];

    private boolean askedForBatteryExemption;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        PlayerService.loadState(this);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        getWindow().setDecorFitsSystemWindows(false);
        density = getResources().getDisplayMetrics().density;
        bold = loadFont(700);
        extraBold = loadFont(800);

        buildPage();
        setContentView(page);

        refresh();
        updateBackdrop(1);
        animateButtons(1);
    }

    private void buildPage() {
        page =
                new LinearLayout(this) {
                    @Override
                    protected void onDraw(Canvas canvas) {
                        GlassRenderer.drawBackdrop(canvas, getWidth(), getHeight());
                    }
                };
        page.setWillNotDraw(false);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setOnApplyWindowInsetsListener((view, windowInsets) -> {
            Insets insets =
                    windowInsets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            view.setPadding(
                    insets.left + dp(14),
                    insets.top + dp(14),
                    insets.right + dp(14),
                    insets.bottom + dp(12));
            return WindowInsets.CONSUMED;
        });

        title = createText(extraBold, 40, 0xFFFFFFFF);
        page.addView(title, layout(MATCH_PARENT, WRAP_CONTENT, 0, 6, 0, 6, 0));
        status = createText(bold, 16, 0xC4FFFFFF);
        page.addView(status, layout(MATCH_PARENT, WRAP_CONTENT, 0, 6, 0, 6, 16));

        addSoundButtons();

        volumeBar = new VolumeBar(this, bold);
        page.addView(volumeBar, layout(MATCH_PARENT, dp(60), 0, 5, 5, 5, 10));

        addTimerBar();

        playButton =
                new GlassButton(
                        this,
                        GlassButton.Style.ROUND,
                        getString(R.string.play),
                        bold,
                        this::togglePlayback);
        LinearLayout.LayoutParams playLayout = layout(dp(88), dp(88), 0, 5, 12, 5, 0);
        playLayout.gravity = Gravity.CENTER_HORIZONTAL;
        page.addView(playButton, playLayout);
    }

    private void addSoundButtons() {
        LinearLayout row = null;
        for (Sound sound : Sound.values()) {
            int index = sound.ordinal();
            if (index % COLUMNS == 0) {
                row = new LinearLayout(this);
                page.addView(row, layout(MATCH_PARENT, 0, 1, 0, 0, 0, 0));
            }
            GlassButton button =
                    new GlassButton(
                            this,
                            GlassButton.Style.TILE,
                            getString(sound.label),
                            bold,
                            () -> play(sound));
            button.setIcon(sound.icon);
            row.addView(button, layout(0, MATCH_PARENT, 1, 5, 5, 5, 5));
            soundButtons[index] = button;
        }
    }

    private void addTimerBar() {
        LinearLayout bar =
                new LinearLayout(this) {
                    private final int[] location = new int[2];

                    @Override
                    protected void onDraw(Canvas canvas) {
                        getLocationInWindow(location);
                        GlassRenderer.drawPane(
                                canvas, location, getWidth(), getHeight(), getHeight() / 2f, 0);
                    }
                };
        bar.setWillNotDraw(false);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(18), dp(5), dp(5), dp(5));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_timer);
        icon.setContentDescription(getString(R.string.timer));
        bar.addView(icon, layout(dp(24), dp(24), 0, 0, 0, 9, 0));

        for (int i = 0; i < timerButtons.length; i++) {
            int minutes = PlayerService.TIMER_OPTIONS[i];
            GlassButton button =
                    new GlassButton(
                            this,
                            GlassButton.Style.CHIP,
                            PlayerService.timerLabel(this, minutes),
                            bold,
                            () -> PlayerService.setTimer(this, minutes));
            button.setContentDescription(describeTimer(minutes));
            bar.addView(button, layout(0, MATCH_PARENT, 1, 0, 0, 0, 0));
            timerButtons[i] = button;
        }

        page.addView(bar, layout(MATCH_PARENT, dp(54), 0, 5, 0, 5, 5));
        timerBar = bar;
    }

    private String describeTimer(int minutes) {
        if (minutes == 0) {
            return getString(R.string.timer_off_description);
        }
        int hours = minutes / 60;
        return hours == 0
                ? getResources().getQuantityString(R.plurals.stop_after_minutes, minutes, minutes)
                : getResources().getQuantityString(R.plurals.stop_after_hours, hours, hours);
    }

    private void togglePlayback() {
        if (PlayerService.isPlaying()) {
            PlayerService.stop();
        } else {
            play(PlayerService.sound());
        }
    }

    private void play(Sound sound) {
        PlayerService.play(this, sound);
        refresh();
        askForBatteryExemption();
    }

    /** Without the exemption, some phones stop the app during the night. */
    @SuppressLint("BatteryLife") // Only a Play Store restriction.
    private void askForBatteryExemption() {
        if (askedForBatteryExemption
                || getSystemService(KeyguardManager.class).isKeyguardLocked()
                || getSystemService(PowerManager.class)
                        .isIgnoringBatteryOptimizations(getPackageName())) {
            return;
        }
        askedForBatteryExemption = true;
        try {
            startActivity(
                    new Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.fromParts("package", getPackageName(), null)));
        } catch (ActivityNotFoundException e) {
            // The device has no such setting.
        }
    }

    /** Updates the screen to match the player. */
    private void refresh() {
        Sound sound = PlayerService.sound();
        boolean playing = PlayerService.isPlaying();
        title.setText(sound.label);
        status.setText(PlayerService.statusText(this));

        for (int i = 0; i < soundButtons.length; i++) {
            boolean selected = i == sound.ordinal();
            soundButtons[i].setSelected(selected);
            soundButtons[i].setGlow(selected ? (playing ? 1 : .3f) : 0);
        }
        for (int i = 0; i < timerButtons.length; i++) {
            boolean selected = PlayerService.TIMER_OPTIONS[i] == PlayerService.timerMinutes();
            timerButtons[i].setSelected(selected);
            timerButtons[i].setGlow(selected ? 1 : 0);
        }
        playButton.setIcon(playing ? R.drawable.ic_stop : R.drawable.ic_play);
        playButton.setContentDescription(getString(playing ? R.string.stop : R.string.play));
        playButton.setGlow(playing ? 0 : 1);
    }

    @Override
    protected void onResume() {
        super.onResume();
        PlayerService.setStateListener(this::refresh);
        refresh();
        volumeBar.syncWithSystem();
        lastFrameNanos = 0;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    protected void onPause() {
        Choreographer.getInstance().removeFrameCallback(this);
        PlayerService.setStateListener(null);
        super.onPause();
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        float elapsed = 0;
        if (lastFrameNanos != 0) {
            elapsed = Math.min(.05f, (frameTimeNanos - lastFrameNanos) / 1e9f);
        }
        lastFrameNanos = frameTimeNanos;
        time += elapsed;

        updateBackdrop(1 - (float) Math.exp(-3 * elapsed));
        animateButtons(1 - (float) Math.exp(-11 * elapsed));
        page.invalidate();
        volumeBar.invalidate();
        timerBar.invalidate();
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void animateButtons(float amount) {
        for (GlassButton button : soundButtons) {
            button.animateGlow(amount);
        }
        for (GlassButton button : timerButtons) {
            button.animateGlow(amount);
        }
        playButton.animateGlow(amount);
    }

    /** Moves the backdrop towards the color and loudness of the current sound. */
    private void updateBackdrop(float amount) {
        Color targetLight = Color.valueOf(PlayerService.sound().lightColor);
        Color targetDeep = Color.valueOf(PlayerService.sound().deepColor);
        for (int i = 0; i < 3; i++) {
            lightColor[i] += (targetLight.getComponent(i) - lightColor[i]) * amount;
            deepColor[i] += (targetDeep.getComponent(i) - deepColor[i]) * amount;
        }
        level += (PlayerService.level() - level) * amount;
        power += ((PlayerService.isPlaying() ? 1 : 0) - power) * amount;
        GlassRenderer.beginFrame(
                Math.max(1, page.getWidth()),
                Math.max(1, page.getHeight()),
                density,
                time,
                level,
                power,
                lightColor,
                deepColor);
    }

    private Typeface loadFont(int weight) {
        return new Typeface.Builder(getAssets(), "nunito.ttf")
                .setFontVariationSettings("'wght' " + weight)
                .setWeight(weight)
                .build();
    }

    private TextView createText(Typeface typeface, float sizeDp, int color) {
        TextView view = new TextView(this);
        view.setTypeface(typeface);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, sizeDp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        return view;
    }

    /** Width and height are in pixels, margins in dp. */
    private LinearLayout.LayoutParams layout(
            int width, int height, float weight, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, height, weight);
        params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return params;
    }

    private int dp(float value) {
        return Math.round(value * density);
    }
}
