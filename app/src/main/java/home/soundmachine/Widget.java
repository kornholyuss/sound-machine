package home.soundmachine;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.util.SizeF;
import android.view.View;
import android.widget.RemoteViews;

import java.util.Map;

/** Home screen widget with play, timer and sound buttons. */
public final class Widget extends AppWidgetProvider {
    private static final String ACTION_TOGGLE = "home.soundmachine.TOGGLE";
    private static final String ACTION_NEXT_TIMER = "home.soundmachine.NEXT_TIMER";
    private static final String ACTION_PLAY_SOUND = "home.soundmachine.PLAY_SOUND";
    private static final String EXTRA_SOUND = "sound";

    private static final int SOUNDS_PER_ROW = 6;
    private static final int BUTTON_COLOR = 0x26FFFFFF;
    private static final int SELECTED_BUTTON_COLOR = 0x70FFFFFF;

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] widgetIds) {
        PlayerService.loadState(context);
        updateAll(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        PlayerService.loadState(context);
        switch (String.valueOf(intent.getAction())) {
            case ACTION_TOGGLE -> PlayerService.toggle(context);
            case ACTION_NEXT_TIMER -> PlayerService.nextTimer(context);
            case ACTION_PLAY_SOUND ->
                    PlayerService.play(context, Sound.values()[intent.getIntExtra(EXTRA_SOUND, 0)]);
            default -> super.onReceive(context, intent);
        }
    }

    static void updateAll(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName provider = new ComponentName(context, Widget.class);
        if (manager.getAppWidgetIds(provider).length == 0) {
            return;
        }
        Bitmap background = Artwork.widgetBackground(PlayerService.sound());
        manager.updateAppWidget(
                provider,
                new RemoteViews(
                        Map.of(
                                new SizeF(100, 40), buildViews(context, background, false, false),
                                new SizeF(240, 40), buildViews(context, background, true, false),
                                new SizeF(240, 130), buildViews(context, background, true, true))));
    }

    private static RemoteViews buildViews(
            Context context, Bitmap background, boolean showTimer, boolean showSounds) {
        Sound current = PlayerService.sound();
        boolean playing = PlayerService.isPlaying();
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget);

        views.setImageViewBitmap(R.id.backdrop, background);
        views.setImageViewResource(R.id.icon, current.icon);
        views.setTextViewText(R.id.title, context.getString(current.label));
        views.setTextViewText(R.id.status, PlayerService.statusText(context));
        views.setOnClickPendingIntent(
                R.id.header,
                PendingIntent.getActivity(
                        context,
                        0,
                        new Intent(context, MainActivity.class),
                        PendingIntent.FLAG_IMMUTABLE));

        views.setTextViewText(
                R.id.timer_text, PlayerService.timerLabel(context, PlayerService.timerMinutes()));
        views.setOnClickPendingIntent(R.id.timer, broadcast(context, ACTION_NEXT_TIMER, 0));

        views.setImageViewResource(R.id.play, playing ? R.drawable.ic_stop : R.drawable.ic_play);
        views.setContentDescription(
                R.id.play, context.getString(playing ? R.string.stop : R.string.play));
        views.setOnClickPendingIntent(R.id.play, broadcast(context, ACTION_TOGGLE, 0));
        setColors(views, R.id.play, current.lightColor, Palette.DARK);

        views.setViewVisibility(R.id.icon, showTimer ? View.VISIBLE : View.GONE);
        views.setViewVisibility(R.id.timer, showTimer ? View.VISIBLE : View.GONE);

        int[] rows = {R.id.sounds_top, R.id.sounds_bottom};
        for (int row : rows) {
            views.setViewVisibility(row, showSounds ? View.VISIBLE : View.GONE);
            views.removeAllViews(row);
        }
        if (showSounds) {
            for (Sound sound : Sound.values()) {
                views.addView(
                        rows[sound.ordinal() / SOUNDS_PER_ROW],
                        buildSoundButton(context, sound, sound == current, playing));
            }
        }
        return views;
    }

    private static RemoteViews buildSoundButton(
            Context context, Sound sound, boolean selected, boolean playing) {
        RemoteViews button = new RemoteViews(context.getPackageName(), R.layout.widget_sound);
        button.setImageViewResource(R.id.sound, sound.icon);
        button.setContentDescription(R.id.sound, context.getString(sound.label));
        button.setOnClickPendingIntent(
                R.id.sound, broadcast(context, ACTION_PLAY_SOUND, sound.ordinal()));
        if (selected && playing) {
            setColors(button, R.id.sound, sound.lightColor, Palette.DARK);
        } else {
            int color = selected ? SELECTED_BUTTON_COLOR : BUTTON_COLOR;
            setColors(button, R.id.sound, color, Palette.LIGHT);
        }
        return button;
    }

    private static void setColors(RemoteViews views, int id, int background, int icon) {
        views.setColorStateList(id, "setBackgroundTintList", ColorStateList.valueOf(background));
        views.setColorStateList(id, "setImageTintList", ColorStateList.valueOf(icon));
    }

    private static PendingIntent broadcast(Context context, String action, int sound) {
        Intent intent =
                new Intent(context, Widget.class).setAction(action).putExtra(EXTRA_SOUND, sound);
        return PendingIntent.getBroadcast(
                context,
                sound,
                intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
}
