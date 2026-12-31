package de.lion.webshortcut;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

public class BorderSnakeView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path borderPath = new Path();
    private final Path segmentPath = new Path();
    private final PathMeasure pathMeasure = new PathMeasure();
    private float pathLength = 0f;

    private float progress = 0f;
    private boolean isSnakeMode = false;
    private int currentColor = Color.parseColor("#1A1F2B");
    private final float strokeWidthPx;
    private final float cornerRadiusPx;
    private ValueAnimator snakeAnimator;

    public BorderSnakeView(Context context) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;
        strokeWidthPx = 8f * density;
        cornerRadiusPx = 28f * density;

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(strokeWidthPx);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(currentColor);

        bgBorderPaint.setStyle(Paint.Style.STROKE);
        bgBorderPaint.setStrokeWidth(strokeWidthPx * 0.6f);
        bgBorderPaint.setColor(Color.parseColor("#2200FF66"));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        borderPath.reset();
        float half = strokeWidthPx / 2f;
        RectF rect = new RectF(half, half, w - half, h - half);
        borderPath.addRoundRect(rect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW);
        pathMeasure.setPath(borderPath, true);
        pathLength = pathMeasure.getLength();
    }

    public void setBorderColor(int color, boolean snake) {
        this.currentColor = color;
        this.paint.setColor(color);
        this.bgBorderPaint.setColor(Color.argb(40, Color.red(color), Color.green(color), Color.blue(color)));
        if (snake) {
            startSnake();
        } else {
            stopSnake();
        }
        invalidate();
    }

    public void startSnake() {
        if (isSnakeMode) return;
        isSnakeMode = true;
        if (snakeAnimator != null) snakeAnimator.cancel();
        snakeAnimator = ValueAnimator.ofFloat(0f, 1f);
        snakeAnimator.setDuration(2400);
        snakeAnimator.setRepeatCount(ValueAnimator.INFINITE);
        snakeAnimator.setInterpolator(new LinearInterpolator());
        snakeAnimator.addUpdateListener(anim -> {
            progress = (float) anim.getAnimatedValue();
            invalidate();
        });
        snakeAnimator.start();
    }

    public void stopSnake() {
        isSnakeMode = false;
        if (snakeAnimator != null) {
            snakeAnimator.cancel();
            snakeAnimator = null;
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (pathLength <= 0f) return;

        if (!isSnakeMode) {
            canvas.drawPath(borderPath, paint);
            return;
        }

        canvas.drawPath(borderPath, bgBorderPaint);

        float snakeLen = pathLength * 0.35f;
        float start = progress * pathLength;
        float end = start + snakeLen;

        segmentPath.reset();
        if (end <= pathLength) {
            pathMeasure.getSegment(start, end, segmentPath, true);
        } else {
            pathMeasure.getSegment(start, pathLength, segmentPath, true);
            pathMeasure.getSegment(0f, end - pathLength, segmentPath, true);
        }
        canvas.drawPath(segmentPath, paint);
    }
}
