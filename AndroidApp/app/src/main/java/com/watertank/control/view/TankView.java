package com.watertank.control.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * Custom 3D-styled cylindrical glass/steel water tank with animated waves,
 * rising micro-bubbles, adaptive level colors, and specular highlights.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class TankView extends View {

    private final Paint cylinderBackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waterPaint        = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waterWaveBackPaint= new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waterTopPaint     = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specularPaint     = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint          = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimStrokePaint    = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubblePaint       = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint         = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markPaint         = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint       = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Path clipPath = new Path();
    private final Path waveFrontPath = new Path();
    private final Path waveBackPath = new Path();

    private float levelPercent = 0f;
    private float targetPercent = 0f;
    private float wavePhase = 0f;
    private float bubblePhase = 0f;
    private float density = 1f;

    private static final float ANIM_SPEED = 0.12f;

    public TankView(Context context) {
        super(context);
        init();
    }

    public TankView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public TankView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        density = getResources().getDisplayMetrics().density;

        cylinderBackPaint.setStyle(Paint.Style.FILL);
        waterPaint.setStyle(Paint.Style.FILL);
        waterWaveBackPaint.setStyle(Paint.Style.FILL);
        waterTopPaint.setStyle(Paint.Style.FILL);
        specularPaint.setStyle(Paint.Style.FILL);

        rimPaint.setStyle(Paint.Style.FILL);
        rimStrokePaint.setStyle(Paint.Style.STROKE);
        rimStrokePaint.setStrokeWidth(1.5f * density);
        rimStrokePaint.setColor(0xFF64748B);

        bubblePaint.setStyle(Paint.Style.FILL);
        bubblePaint.setColor(0x55FFFFFF);

        tickPaint.setColor(0xFF94A3B8);
        tickPaint.setStrokeWidth(1.5f * density);

        markPaint.setColor(0xFF475569);
        markPaint.setTextSize(10.5f * density);
        markPaint.setTextAlign(Paint.Align.LEFT);
        markPaint.setFakeBoldText(true);

        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(0x1A0F172A);
    }

    public void setLevel(float pct) {
        if (pct < 0) pct = 0;
        if (pct > 100) pct = 100;
        targetPercent = pct;
        postInvalidateOnAnimation();
    }

    public float getLevel() {
        return targetPercent;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        if (Math.abs(levelPercent - targetPercent) > 0.1f) {
            levelPercent += (targetPercent - levelPercent) * ANIM_SPEED;
        } else {
            levelPercent = targetPercent;
        }

        wavePhase += 0.08f;
        if (wavePhase > (float) (Math.PI * 200)) wavePhase = 0f;
        bubblePhase += 0.015f;
        if (bubblePhase > 1f) bubblePhase -= 1f;

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float padLeft = w * 0.08f;
        float padRight = w * 0.24f; // space for % scale on the right
        float padY = h * 0.07f;

        float tankLeft = padLeft;
        float tankRight = w - padRight;
        float tankWidth = tankRight - tankLeft;
        if (tankWidth <= 20f) return;

        float ellipseHeight = tankWidth * 0.20f;
        float tankTop = padY + ellipseHeight * 0.6f;
        float tankBottom = h - padY - ellipseHeight * 0.6f;
        float tankHeight = tankBottom - tankTop;
        if (tankHeight <= 20f) return;

        // 1. Soft floor shadow under the tank
        RectF floorShadow = new RectF(
                tankLeft + tankWidth * 0.05f,
                tankBottom - ellipseHeight * 0.35f + 5f * density,
                tankRight - tankWidth * 0.05f,
                tankBottom + ellipseHeight * 0.65f + 5f * density
        );
        canvas.drawOval(floorShadow, shadowPaint);

        // 2. Bottom steel base flange
        RectF bottomOuter = new RectF(
                tankLeft - 3f * density, tankBottom - ellipseHeight / 2f,
                tankRight + 3f * density, tankBottom + ellipseHeight / 2f + 4f * density
        );
        LinearGradient flangeGrad = new LinearGradient(
                tankLeft, 0, tankRight, 0,
                new int[]{0xFF475569, 0xFF94A3B8, 0xFFCBD5E1, 0xFF64748B, 0xFF334155},
                new float[]{0f, 0.22f, 0.45f, 0.78f, 1f},
                Shader.TileMode.CLAMP
        );
        rimPaint.setShader(flangeGrad);
        canvas.drawOval(bottomOuter, rimPaint);
        rimPaint.setShader(null);

        // 3. Cylinder body clip path (rounded bottom + straight walls + top)
        clipPath.reset();
        clipPath.moveTo(tankLeft, tankTop);
        clipPath.lineTo(tankLeft, tankBottom);
        clipPath.arcTo(new RectF(tankLeft, tankBottom - ellipseHeight / 2f, tankRight, tankBottom + ellipseHeight / 2f),
                180f, -180f, false);
        clipPath.lineTo(tankRight, tankTop);
        clipPath.close();

        // Draw empty glass/metallic interior with 3D cylindrical shading
        LinearGradient bodyGrad = new LinearGradient(
                tankLeft, 0, tankRight, 0,
                new int[]{0xFFCBD5E1, 0xFFF1F5F9, 0xFFFFFFFF, 0xFFE2E8F0, 0xFF94A3B8},
                new float[]{0f, 0.20f, 0.42f, 0.75f, 1f},
                Shader.TileMode.CLAMP
        );
        cylinderBackPaint.setShader(bodyGrad);
        canvas.save();
        canvas.clipPath(clipPath);
        canvas.drawRect(tankLeft, tankTop, tankRight, tankBottom + ellipseHeight, cylinderBackPaint);
        cylinderBackPaint.setShader(null);

        // 4. Water fill & animated dual waves
        float waterHeight = tankHeight * (levelPercent / 100f);
        if (waterHeight > 1f) {
            float waterTop = tankBottom - waterHeight;

            // Adaptive colors based on water level
            int colorTop, colorMid, colorBot, colorWaveBack;
            if (levelPercent < 15f) {
                colorTop = 0xFFFCA5A5;
                colorMid = 0xFFEF4444;
                colorBot = 0xFF991B1B;
                colorWaveBack = 0x99DC2626;
            } else if (levelPercent < 35f) {
                colorTop = 0xFFFDE047;
                colorMid = 0xFFF59E0B;
                colorBot = 0xFFB45309;
                colorWaveBack = 0x99D97706;
            } else {
                colorTop = 0xFF38BDF8;
                colorMid = 0xFF0284C7;
                colorBot = 0xFF075985;
                colorWaveBack = 0x990369A1;
            }

            float waveAmp = Math.min(4.5f * density, waterHeight * 0.25f);
            if (levelPercent > 98f) waveAmp *= 0.3f;

            // Back wave
            waveBackPath.reset();
            waveBackPath.moveTo(tankLeft, tankBottom + ellipseHeight);
            waveBackPath.lineTo(tankLeft, waterTop);
            int steps = 28;
            for (int i = 0; i <= steps; i++) {
                float x = tankLeft + (tankWidth * i / steps);
                float y = waterTop + (float) Math.sin((i / (float) steps) * Math.PI * 2.2 - wavePhase * 0.85f) * waveAmp;
                waveBackPath.lineTo(x, y);
            }
            waveBackPath.lineTo(tankRight, tankBottom + ellipseHeight);
            waveBackPath.close();
            waterWaveBackPaint.setColor(colorWaveBack);
            canvas.drawPath(waveBackPath, waterWaveBackPaint);

            // Front wave + main water body gradient
            waveFrontPath.reset();
            waveFrontPath.moveTo(tankLeft, tankBottom + ellipseHeight);
            waveFrontPath.lineTo(tankLeft, waterTop);
            for (int i = 0; i <= steps; i++) {
                float x = tankLeft + (tankWidth * i / steps);
                float y = waterTop + (float) Math.sin((i / (float) steps) * Math.PI * 2.0 + wavePhase) * waveAmp;
                waveFrontPath.lineTo(x, y);
            }
            waveFrontPath.lineTo(tankRight, tankBottom + ellipseHeight);
            waveFrontPath.close();

            LinearGradient waterGrad = new LinearGradient(
                    0, waterTop, 0, tankBottom + ellipseHeight * 0.5f,
                    new int[]{colorTop, colorMid, colorBot},
                    new float[]{0f, 0.45f, 1f},
                    Shader.TileMode.CLAMP
            );
            waterPaint.setShader(waterGrad);
            canvas.drawPath(waveFrontPath, waterPaint);
            waterPaint.setShader(null);

            // 3D elliptical meniscus on top of water
            RectF waterMeniscus = new RectF(
                    tankLeft, waterTop - ellipseHeight * 0.26f,
                    tankRight, waterTop + ellipseHeight * 0.26f
            );
            waterTopPaint.setColor(colorTop);
            waterTopPaint.setAlpha(180);
            canvas.drawOval(waterMeniscus, waterTopPaint);
            waterTopPaint.setAlpha(255);

            // Rising micro-bubbles inside water
            if (waterHeight > 20f * density) {
                float[] bxFrac = {0.22f, 0.48f, 0.72f, 0.35f, 0.62f};
                float[] bOffset = {0.0f, 0.35f, 0.65f, 0.2f, 0.8f};
                float[] bRadius = {2.2f, 3.0f, 1.8f, 2.5f, 2.0f};
                for (int i = 0; i < bxFrac.length; i++) {
                    float progress = (bubblePhase + bOffset[i]) % 1f;
                    float by = tankBottom - progress * (waterHeight - 6f * density);
                    if (by > waterTop + 4f * density) {
                        float bx = tankLeft + tankWidth * bxFrac[i]
                                + (float) Math.sin(progress * Math.PI * 4 + i) * 3f * density;
                        canvas.drawCircle(bx, by, bRadius[i] * density, bubblePaint);
                    }
                }
            }
        }

        // 5. Vertical glass specular highlight strip on the front-left
        LinearGradient glassHighlight = new LinearGradient(
                tankLeft + tankWidth * 0.10f, 0,
                tankLeft + tankWidth * 0.28f, 0,
                new int[]{0x00FFFFFF, 0x66FFFFFF, 0x11FFFFFF},
                null, Shader.TileMode.CLAMP
        );
        specularPaint.setShader(glassHighlight);
        canvas.drawRect(
                tankLeft + tankWidth * 0.10f, tankTop,
                tankLeft + tankWidth * 0.28f, tankBottom + ellipseHeight,
                specularPaint
        );
        specularPaint.setShader(null);

        canvas.restore(); // end cylinder clip

        // 6. Crisp outer glass/steel wall strokes
        canvas.drawLine(tankLeft, tankTop, tankLeft, tankBottom, rimStrokePaint);
        canvas.drawLine(tankRight, tankTop, tankRight, tankBottom, rimStrokePaint);

        // 7. Top metallic collar & opening
        RectF topOuter = new RectF(
                tankLeft - 3f * density, tankTop - ellipseHeight / 2f,
                tankRight + 3f * density, tankTop + ellipseHeight / 2f
        );
        rimPaint.setShader(flangeGrad);
        canvas.drawOval(topOuter, rimPaint);
        rimPaint.setShader(null);
        canvas.drawOval(topOuter, rimStrokePaint);

        RectF topInner = new RectF(
                tankLeft + tankWidth * 0.05f, tankTop - ellipseHeight * 0.35f,
                tankRight - tankWidth * 0.05f, tankTop + ellipseHeight * 0.35f
        );
        rimPaint.setColor(0xFF1E293B);
        canvas.drawOval(topInner, rimPaint);

        // 8. Scale markings on the right (0%, 25%, 50%, 75%, 100%)
        for (int i = 0; i <= 4; i++) {
            float y = tankBottom - (tankHeight * i / 4f);
            canvas.drawLine(tankRight + 5f * density, y, tankRight + 11f * density, y, tickPaint);
            String label = (i * 25) + "%";
            canvas.drawText(label, tankRight + 14f * density, y + 3.5f * density, markPaint);
        }

        // Continuous smooth animation for waves & bubbles
        postInvalidateOnAnimation();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredW = (int) (180 * density);
        int desiredH = (int) (260 * density);
        int w = resolveSize(desiredW, widthMeasureSpec);
        int h = resolveSize(desiredH, heightMeasureSpec);
        setMeasuredDimension(w, h);
    }
}
