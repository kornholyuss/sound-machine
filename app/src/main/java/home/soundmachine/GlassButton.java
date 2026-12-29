package home.soundmachine;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.Button;

/** A glass button with an icon, a label or both, that lights up when selected. */
@SuppressLint("ViewConstructor")
final class GlassButton extends View {
    enum Style {
        /** A rounded tile with an icon above its label. */
        TILE,
        /** A round button with only an icon. */
        ROUND,
        /** A label that has no background until it is selected. */
        CHIP
    }

    private static final float PRESSED_SCALE = .93f;

    /** Height of the capitals relative to the text size. */
    private static final float CAP_HEIGHT = .72f;

    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int[] location = new int[2];
    private final float density = getResources().getDisplayMetrics().density;
    private final Style style;
    private final String label;
    private Drawable icon;
    private float glow;
    private float targetGlow;
    private float contentScale = 1;

    GlassButton(Context context, Style style, String label, Typeface typeface, Runnable onClick) {
        super(context);
        this.style = style;
        this.label = label;
        setContentDescription(label);
        labelPaint.setTypeface(typeface);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        setOnClickListener(view -> {
            performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            onClick.run();
        });
    }

    void setIcon(int drawable) {
        icon = getContext().getDrawable(drawable).mutate();
        invalidate();
    }

    /** Sets the brightness to animate to, from 0 to 1. */
    void setGlow(float glow) {
        targetGlow = glow;
    }

    /** Moves the glow closer to its target. Called once per frame. */
    void animateGlow(float amount) {
        boolean visible = style != Style.CHIP || glow > 0;
        glow += (targetGlow - glow) * amount;
        if (Math.abs(targetGlow - glow) < .003f) {
            glow = targetGlow;
        }
        if (visible || glow > 0) {
            invalidate();
        }
    }

    @Override
    public void setPressed(boolean pressed) {
        if (pressed != isPressed()) {
            float scale = pressed ? PRESSED_SCALE : 1;
            animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .setDuration(pressed ? 90 : 340)
                    .setInterpolator(
                            pressed
                                    ? new PathInterpolator(.2f, 0, 0, 1)
                                    : new OvershootInterpolator(2.4f));
        }
        super.setPressed(pressed);
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        if (style == Style.ROUND) {
            return;
        }
        float fontScale = Math.min(1.25f, getResources().getConfiguration().fontScale);
        float textSize = 14.5f * density * fontScale;
        if (style == Style.TILE) {
            float needed = 38 * density + textSize * CAP_HEIGHT;
            contentScale = Math.min(1, (height - 26 * density) / needed);
            textSize *= contentScale;
        }
        labelPaint.setTextSize(textSize);

        float maxWidth = width - (style == Style.CHIP ? 10 : 24) * density;
        float labelWidth = labelPaint.measureText(label);
        if (labelWidth > maxWidth) {
            labelPaint.setTextSize(textSize * maxWidth / labelWidth);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float width = getWidth();
        float height = getHeight();
        getLocationInWindow(location);
        int contentColor =
                Palette.blend(
                        Palette.LIGHT, Palette.DARK, Math.max(0, Math.min(1, glow * 2 - .7f)));

        switch (style) {
            case ROUND -> {
                GlassRenderer.drawPane(canvas, location, width, height, height / 2, glow);
                float iconSize = 38 * density;
                drawIcon(canvas, (height - iconSize) / 2, iconSize, contentColor);
            }
            case TILE -> {
                float radius = Math.min(24 * density, height * .3f);
                GlassRenderer.drawPane(canvas, location, width, height, radius, glow);
                float iconSize = 29 * density * contentScale;
                float gap = 9 * density * contentScale;
                float labelHeight = labelPaint.getTextSize() * CAP_HEIGHT;
                float top = (height - iconSize - gap - labelHeight) / 2;
                drawIcon(canvas, top, iconSize, contentColor);
                drawLabel(canvas, top + iconSize + gap + labelHeight, contentColor);
            }
            case CHIP -> {
                if (glow > 0) {
                    canvas.saveLayerAlpha(0, 0, width, height, (int) (255 * glow));
                    float radius = Math.min(width, height) / 2;
                    GlassRenderer.drawPane(canvas, location, width, height, radius, 1);
                    canvas.restore();
                }
                float labelHeight = labelPaint.getTextSize() * CAP_HEIGHT;
                drawLabel(canvas, (height + labelHeight) / 2, contentColor);
            }
        }
    }

    private void drawIcon(Canvas canvas, float top, float size, int color) {
        int x = Math.round((getWidth() - size) / 2);
        int y = Math.round(top);
        icon.setBounds(x, y, x + Math.round(size), y + Math.round(size));
        icon.setTint(color);
        icon.draw(canvas);
    }

    private void drawLabel(Canvas canvas, float baseline, int color) {
        labelPaint.setColor(color);
        canvas.drawText(label, getWidth() / 2f, baseline, labelPaint);
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(Button.class.getName());
    }
}
