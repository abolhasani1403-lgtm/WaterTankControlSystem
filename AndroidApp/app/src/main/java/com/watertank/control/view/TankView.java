package com.watertank.control.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * Custom view that draws a 3D-like cylindrical water tank.
 * The water level animates smoothly when set.
 *
 * Author: Ehsan Abolhasani (احسان ابوالحسنی)
 */
public class TankView extends View {

    private static final int BACKGROUND_COLOR = 0xFFF5F7FA;
    private static final int TANK_WALL_COLOR  = 0xFF90A4AE;
    private static final int TANK_WALL_DARK   = 0xFF546E7A;
    private static final int TANK_EMPTY_COLOR = 0xFFECEFF1;
    private static final int WATER_TOP_COLOR  = 0xFF64B5F6;
    private static final int WATER_MID_COLOR  = 0xFF1976D2;
    private static final int WATER_BOTTOM_COLOR= 0xFF0D47A1;

    private final Paint wallPaint     = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wallDarkPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emptyPaint    = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waterPaint    = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint waterTopPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint     = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint     = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ellipsePaint  = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float levelPercent = 0f;     // 0..100, current displayed
    private float targetPercent = 0f;    // 0..100, target

    private static final float ANIM_SPEED = 0.15f;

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
        wallPaint.setColor(TANK_WALL_COLOR);
        wallPaint.setStyle(Paint.Style.FILL);

        wallDarkPaint.setColor(TANK_WALL_DARK);
        wallDarkPaint.setStyle(Paint.Style.FILL);

        emptyPaint.setColor(TANK_EMPTY_COLOR);
        emptyPaint.setStyle(Paint.Style.FILL);

        waterPaint.setStyle(Paint.Style.FILL);

        waterTopPaint.setColor(WATER_TOP_COLOR);
        waterTopPaint.setStyle(Paint.Style.FILL);

        textPaint.setColor(0xFF37474F);
        textPaint.setTextSize(28f);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setFakeBoldText(true);

        gridPaint.setColor(0x33FFFFFF);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f);

        ellipsePaint.setStyle(Paint.Style.FILL);
    }

    public void setLevel(float pct) {
        if (pct < 0) pct = 0;
        if (pct > 100) pct = 100;
        targetPercent = pct;
        invalidate();
    }

    public float getLevel() { return targetPercent; }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        // Smooth animation toward target
        if (Math.abs(levelPercent - targetPercent) > 0.1f) {
            levelPercent += (targetPercent - levelPercent) * ANIM_SPEED;
        } else {
            levelPercent = targetPercent;
        }

        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        // Background
        canvas.drawColor(BACKGROUND_COLOR);

        // Tank dimensions: leave some padding
        float padX = w * 0.15f;
        float padY = h * 0.08f;
        float tankLeft = padX;
        float tankRight = w - padX;
        float tankTop = padY + 20f;  // space for top ellipse
        float tankBottom = h - padY - 20f;  // space for bottom ellipse
        float tankWidth = tankRight - tankLeft;
        float tankHeight = tankBottom - tankTop;
        float ellipseHeight = tankWidth * 0.18f;  // 3D ellipse height

        // ---- Draw bottom ellipse (full) ----
        RectF bottomEllipse = new RectF(
            tankLeft, tankBottom - ellipseHeight / 2,
            tankRight, tankBottom + ellipseHeight / 2
        );
        ellipsePaint.setColor(TANK_WALL_DARK);
        canvas.drawOval(bottomEllipse, ellipsePaint);

        // ---- Draw tank body (back wall) ----
        // Vertical rectangle representing the inside
        RectF bodyRect = new RectF(tankLeft, tankTop, tankRight, tankBottom);
        emptyPaint.setColor(TANK_EMPTY_COLOR);
        canvas.drawRect(bodyRect, emptyPaint);

        // ---- Draw water ----
        float waterHeight = tankHeight * (levelPercent / 100f);
        if (waterHeight > 0) {
            float waterTop = tankBottom - waterHeight;
            // Water body
            RectF waterRect = new RectF(tankLeft, waterTop, tankRight, tankBottom);
            LinearGradient waterGradient = new LinearGradient(
                0, waterTop, 0, tankBottom,
                new int[]{WATER_TOP_COLOR, WATER_MID_COLOR, WATER_BOTTOM_COLOR},
                null, Shader.TileMode.CLAMP
            );
            waterPaint.setShader(waterGradient);
            canvas.drawRect(waterRect, waterPaint);
            waterPaint.setShader(null);

            // Water top ellipse (gives 3D effect)
            RectF waterTopEllipse = new RectF(
                tankLeft, waterTop - ellipseHeight / 2,
                tankRight, waterTop + ellipseHeight / 2
            );
            waterTopPaint.setColor(WATER_TOP_COLOR);
            canvas.drawOval(waterTopEllipse, waterTopPaint);

            // Subtle highlight on water top (specular)
            Paint highlight = new Paint(Paint.ANTI_ALIAS_FLAG);
            highlight.setColor(0x66FFFFFF);
            RectF hl = new RectF(
                tankLeft + tankWidth * 0.15f, waterTop - ellipseHeight / 4,
                tankLeft + tankWidth * 0.55f, waterTop + ellipseHeight / 4
            );
            canvas.drawOval(hl, highlight);
        }

        // ---- Draw top ellipse (tank opening, drawn AFTER water for layering) ----
        RectF topEllipse = new RectF(
            tankLeft, tankTop - ellipseHeight / 2,
            tankRight, tankTop + ellipseHeight / 2
        );
        // Shadow ring (darker)
        ellipsePaint.setColor(TANK_WALL_DARK);
        canvas.drawOval(topEllipse, ellipsePaint);
        // Inner darker hole
        RectF innerTop = new RectF(
            tankLeft + tankWidth * 0.04f, tankTop - ellipseHeight / 2 + ellipseHeight * 0.15f,
            tankRight - tankWidth * 0.04f, tankTop + ellipseHeight / 2 - ellipseHeight * 0.15f
        );
        ellipsePaint.setColor(0xFF37474F);
        canvas.drawOval(innerTop, ellipsePaint);

        // ---- Draw side walls (front face) ----
        // Left wall
        Path leftWall = new Path();
        leftWall.moveTo(tankLeft, tankTop);
        leftWall.lineTo(tankLeft - 8f, tankTop - 4f);
        leftWall.lineTo(tankLeft - 8f, tankBottom - 4f);
        leftWall.lineTo(tankLeft, tankBottom);
        leftWall.close();
        wallDarkPaint.setColor(TANK_WALL_DARK);
        canvas.drawPath(leftWall, wallDarkPaint);

        // Right wall (lighter, gives 3D shading)
        Path rightWall = new Path();
        rightWall.moveTo(tankRight, tankTop);
        rightWall.lineTo(tankRight + 8f, tankTop - 4f);
        rightWall.lineTo(tankRight + 8f, tankBottom - 4f);
        rightWall.lineTo(tankRight, tankBottom);
        rightWall.close();
        wallPaint.setColor(TANK_WALL_COLOR);
        canvas.drawPath(rightWall, wallPaint);

        // ---- Draw level markings (every 25%) ----
        Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        markPaint.setColor(0xFF607D8B);
        markPaint.setTextSize(20f);
        markPaint.setTextAlign(Paint.Align.LEFT);

        for (int i = 0; i <= 4; i++) {
            float y = tankBottom - (tankHeight * i / 4f);
            // Tick mark
            Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            tickPaint.setColor(0xFF90A4AE);
            tickPaint.setStrokeWidth(2f);
            canvas.drawLine(tankRight + 10f, y, tankRight + 18f, y, tickPaint);
            // Label
            String label = (i * 25) + "%";
            canvas.drawText(label, tankRight + 22f, y + 6f, markPaint);
        }

        // ---- Animate if level still changing ----
        if (Math.abs(levelPercent - targetPercent) > 0.1f) {
            invalidate();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredW = 220;
        int desiredH = 300;
        int w = resolveSize(desiredW, widthMeasureSpec);
        int h = resolveSize(desiredH, heightMeasureSpec);
        setMeasuredDimension(w, h);
    }
}
