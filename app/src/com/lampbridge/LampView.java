package com.lampbridge;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/** A picture of the light as last commanded: the main disc and the ring around it. */
public class LampView extends View {
    private static final int WARM = 0xffffa743, NEUTRAL = 0xffffe9c4, COOL = 0xffd6e8ff;
    private static final int UNLIT = 0xff2a3140;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean on, ringOn;
    private int brightness = 100, kelvin = 4600;
    /* What is drawn, which glides towards what was asked for. */
    private float glow, ringGlow, level = 1f, warmth = 4600;
    private ValueAnimator animator;
    private boolean drawnOnce;
    private boolean ringVisible = true;

    public LampView(Context context) {
        super(context);
    }

    public void setRingVisible(boolean visible) {
        ringVisible = visible;
        invalidate();
    }

    public void show(boolean on, boolean ringOn, int brightness, int kelvin) {
        if (drawnOnce && this.on == on && this.ringOn == ringOn && this.brightness == brightness
                && this.kelvin == kelvin) {
            return;
        }
        this.on = on;
        this.ringOn = ringOn;
        this.brightness = brightness;
        this.kelvin = kelvin;
        setContentDescription("Main light " + (on ? "on, " + brightness + " percent" : "off")
                + ". Ring light " + (ringOn ? "on" : "off") + ". Tap to switch the main light.");

        float glowFrom = glow, ringFrom = ringGlow, levelFrom = level, warmthFrom = warmth;
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(drawnOnce ? 320 : 0);
        animator.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            glow = glowFrom + ((on ? 1 : 0) - glowFrom) * t;
            ringGlow = ringFrom + ((ringOn ? 1 : 0) - ringFrom) * t;
            level = levelFrom + (brightness / 100f - levelFrom) * t;
            warmth = warmthFrom + (kelvin - warmthFrom) * t;
            invalidate();
        });
        animator.start();
        drawnOnce = true;
    }

    private int colour() {
        float t = (warmth - LampState.WARMEST_K) / (LampState.COOLEST_K - LampState.WARMEST_K);
        t = Math.max(0, Math.min(1, t));
        return t < 0.5f ? mix(WARM, NEUTRAL, t * 2) : mix(NEUTRAL, COOL, t * 2 - 1);
    }

    private static int mix(int a, int b, float t) {
        return Color.rgb(
                (int) (Color.red(a) + (Color.red(b) - Color.red(a)) * t),
                (int) (Color.green(a) + (Color.green(b) - Color.green(a)) * t),
                (int) (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t));
    }

    private static int alpha(int colour, int alpha) {
        return (colour & 0x00ffffff) | alpha << 24;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f, cy = getHeight() / 2f;
        float size = Math.min(cx, cy);
        int lit = colour();

        paint.setStyle(Paint.Style.FILL);
        if (glow > 0) {
            paint.setShader(new RadialGradient(cx, cy, size, new int[] {
                    alpha(lit, (int) ((40 + 110 * level) * glow)), alpha(lit, 0)},
                    new float[] {0.45f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, size, paint);
            paint.setShader(null);
        }
        int disc = mix(UNLIT, mix(UNLIT, lit, 0.35f + 0.65f * level), glow);
        paint.setColor(disc);
        canvas.drawCircle(cx, cy, size * 0.52f, paint);

        if (!ringVisible) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(size * 0.055f);
        paint.setColor(mix(UNLIT, Ui.ACCENT, ringGlow));
        canvas.drawCircle(cx, cy, size * 0.68f, paint);
    }
}
