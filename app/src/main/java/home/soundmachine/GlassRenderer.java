package home.soundmachine;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RuntimeShader;

/**
 * Draws the animated backdrop and the glass panes on top of it.
 *
 * <p>A pane doesn't read back what is behind it. The shader draws the same backdrop again, blurred
 * and refracted near the edges, which is much cheaper than a real blur.
 */
final class GlassRenderer {
    private static final String SHADER_SOURCE =
            """
            uniform float2 scene;    // window size
            uniform float2 origin;   // position of the pane in the window
            uniform float2 pane;     // size of the pane, or zero to draw the backdrop
            uniform float radius;
            uniform float glow;
            uniform float time;
            uniform float level;
            uniform float power;
            uniform float dp;
            uniform float3 lightColor;
            uniform float3 deepColor;

            const float2 TO_LIGHT = float2(-.5, -.87);

            float hash(float2 p) {
                p = fract(p * float2(.1031, .1030));
                p += dot(p, p.yx + 33.33);
                return fract((p.x + p.y) * p.x);
            }

            float3 orb(float3 color, float2 p, float2 center, float r, float blur,
                    float3 lit, float3 shaded, float opacity) {
                float2 d = p - center;
                float shade = clamp(.5 + .5 * dot(d, TO_LIGHT) / r, 0., 1.);
                float coverage = 1. - smoothstep(r - blur, r + blur, length(d));
                return mix(color, mix(shaded, lit, shade * shade), opacity * coverage);
            }

            float stars(float2 position) {
                float2 grid = position / (30. * dp);
                float2 cell = floor(grid);
                float seed = hash(cell);
                if (seed < .62) {
                    return 0.;
                }
                float2 center = .2 + .6 * float2(hash(cell + 7.), hash(cell + 19.));
                float star = 1. - smoothstep(.35, 1.1, length(grid - cell - center) * 30.);
                float twinkle = .55 + .45 * sin(time * (.5 + seed) + seed * 40.);
                return star * twinkle * (seed - .5) * (1. - .8 * position.y / scene.y);
            }

            float3 backdrop(float2 position, float blur) {
                float2 p = position / scene.x;
                float bottom = scene.y / scene.x;
                float on = .5 + .5 * power;

                float2 moon = float2(.87 + .016 * sin(time * .13), .345 + .014 * cos(time * .11));
                float moonRadius = .170 + .010 * level;

                float3 color = mix(float3(.026, .036, .072), float3(.050, .052, .088),
                        p.y / bottom);
                color += deepColor * on * .42 * exp(-2.6 * length(p - float2(.45, bottom * 1.02)));
                color += deepColor * on * .30 * exp(-3.4 * length(p - float2(.02, bottom * .42)));
                color += lightColor * on * (.13 + .26 * level)
                        * exp(-5.5 * max(0., length(p - moon) - moonRadius));
                if (pane.x < 1.) {
                    color += stars(position);
                }

                color = orb(color, p,
                        float2(.10 + .05 * sin(time * .071), bottom * .47 + .06 * cos(time * .083)),
                        .27, blur, deepColor * .95, deepColor * .25, .85 * on);
                color = orb(color, p,
                        float2(.93 + .04 * cos(time * .061), bottom * .66 + .07 * sin(time * .077)),
                        .23, blur, mix(deepColor, lightColor, .45) * .8, deepColor * .35, .80 * on);
                color = orb(color, p,
                        float2(.27 + .05 * sin(time * .053 + 2.),
                                bottom * .925 + .02 * cos(time * .09)),
                        .13, blur, mix(deepColor, lightColor, .30) * .8, deepColor * .3, .85 * on);
                return orb(color, p, moon, moonRadius, blur,
                        lightColor, mix(deepColor, lightColor, .25),
                        .62 + .30 * on * (.6 + .4 * level));
            }

            half4 main(float2 p) {
                float3 color;
                float alpha = 1.;
                if (pane.x < 1.) {
                    color = backdrop(p, .0025);
                } else {
                    // Signed distance to the rounded edge, and the direction pointing out of it.
                    float2 fromCenter = p - pane * .5;
                    float2 d = abs(fromCenter) - pane * .5 + radius;
                    float2 corner = max(d, 0.);
                    float edgeDistance = length(corner) + min(max(d.x, d.y), 0.) - radius;
                    float2 normal = d.x > d.y ? float2(1., 0.) : float2(0., 1.);
                    if (d.x > 0. && d.y > 0.) {
                        normal = corner / max(length(corner), .001);
                    }
                    normal *= float2(fromCenter.x < 0. ? -1. : 1., fromCenter.y < 0. ? -1. : 1.);

                    float edge = clamp(1. + edgeDistance / (15. * dp), 0., 1.);
                    float down = p.y / pane.y;
                    color = backdrop(origin + p - normal * edge * edge * 34. * dp, .11);
                    color = color * 1.10 + .052 + .030 * (1. - down) + .045 * edge * edge * edge;
                    float3 lit = mix(lightColor, float3(1.), .22) * (.97 - .13 * down);
                    color = mix(color, lit, glow * .94);

                    float facing = dot(normal, TO_LIGHT);
                    float rim = .09 + .40 * pow(max(facing, 0.), 2.)
                            + .15 * pow(max(-facing, 0.), 2.);
                    color += rim * smoothstep(-1.7 * dp, -.5 * dp, edgeDistance) * (1. - .5 * glow);
                    alpha = clamp(.5 - edgeDistance, 0., 1.);
                }

                // Dithering, to avoid visible banding in the dark areas.
                color += (hash(p + fract(time) * 61.) - .5) / 160.;
                return half4(half3(clamp(color, 0., 1.)) * alpha, alpha);
            }
            """;

    private static final RuntimeShader SHADER = new RuntimeShader(SHADER_SOURCE);
    private static final Paint PAINT = new Paint();

    private GlassRenderer() {}

    /** Sets everything that stays the same within a frame. */
    static void beginFrame(
            float width,
            float height,
            float density,
            float time,
            float level,
            float power,
            float[] lightColor,
            float[] deepColor) {
        SHADER.setFloatUniform("scene", width, height);
        SHADER.setFloatUniform("dp", density);
        SHADER.setFloatUniform("time", time);
        SHADER.setFloatUniform("level", level);
        SHADER.setFloatUniform("power", power);
        SHADER.setFloatUniform("lightColor", lightColor);
        SHADER.setFloatUniform("deepColor", deepColor);
    }

    static void drawBackdrop(Canvas canvas, float width, float height) {
        SHADER.setFloatUniform("origin", 0, 0);
        SHADER.setFloatUniform("pane", 0, 0);
        SHADER.setFloatUniform("radius", 0);
        SHADER.setFloatUniform("glow", 0);
        draw(canvas, width, height);
    }

    /**
     * Draws a pane that fills the canvas.
     *
     * @param location position of the canvas in the window
     * @param glow 0 for clear glass, 1 for fully lit
     */
    static void drawPane(
            Canvas canvas, int[] location, float width, float height, float radius, float glow) {
        SHADER.setFloatUniform("origin", location[0], location[1]);
        SHADER.setFloatUniform("pane", width, height);
        SHADER.setFloatUniform("radius", radius);
        SHADER.setFloatUniform("glow", glow);
        draw(canvas, width, height);
    }

    private static void draw(Canvas canvas, float width, float height) {
        // The paint keeps a snapshot of the uniforms, so the shader has to be set again.
        PAINT.setShader(SHADER);
        canvas.drawRect(0, 0, width, height, PAINT);
    }
}
