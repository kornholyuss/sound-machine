package home.soundmachine;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/** Static versions of the app's backdrop, for places that can't run the shader. */
final class Artwork {
    private static final int COVER_SIZE = 512;
    private static final int COVER_SKY = 0xFF0B0F1C;
    private static final int WIDGET_SKY = 0xE60B0F1C;

    private Artwork() {}

    static Bitmap widgetBackground(Sound sound) {
        return paintSky(sound, 420, 220, WIDGET_SKY);
    }

    /**
     * Cover art for the media controls. The moon is placed where it doesn't sit behind the text.
     */
    static Bitmap cover(Sound sound) {
        Bitmap bitmap = paintSky(sound, COVER_SIZE, COVER_SIZE, COVER_SKY);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(
                new RadialGradient(
                        COVER_SIZE * .58f,
                        COVER_SIZE * .30f,
                        COVER_SIZE * .36f,
                        sound.lightColor,
                        Palette.blend(sound.lightColor, sound.deepColor, .75f),
                        Shader.TileMode.CLAMP));
        new Canvas(bitmap)
                .drawCircle(COVER_SIZE * .63f, COVER_SIZE * .41f, COVER_SIZE * .16f, paint);
        return bitmap;
    }

    private static Bitmap paintSky(Sound sound, int width, int height, int skyColor) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(skyColor);
        int middleColor = Palette.blend(sound.deepColor, sound.lightColor, .4f);
        drawGlow(canvas, width * .10f, height * .95f, width * .62f, sound.deepColor, 0xE0);
        drawGlow(canvas, width * .62f, height * 1.15f, width * .42f, middleColor, 0x90);
        drawGlow(canvas, width * .90f, height * .05f, width * .50f, sound.lightColor, 0x88);
        return bitmap;
    }

    private static void drawGlow(
            Canvas canvas, float x, float y, float radius, int color, int alpha) {
        int rgb = color & 0xFFFFFF;
        int[] colors = {alpha << 24 | rgb, alpha * 2 / 5 << 24 | rgb, rgb};
        float[] stops = {0, .5f, 1};
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new RadialGradient(x, y, radius, colors, stops, Shader.TileMode.CLAMP));
        canvas.drawCircle(x, y, radius, paint);
    }
}
