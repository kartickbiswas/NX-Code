package com.nexbytex.nxcode.ui.common;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.nexbytex.nxcode.R;

public class NxNotchNavBackground extends Drawable {

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path contourPath = new Path();
    private final Path bodyPath = new Path();
    private final float notchHalfWidthPx;
    private final float notchDepthPx;
    private final float topGapPx;
    private int lastWidth = -1;
    private int lastHeight = -1;

    public NxNotchNavBackground(@NonNull Context context) {
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(ContextCompat.getColor(context, R.color.nx_surface));
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);
        strokePaint.setColor(ContextCompat.getColor(context, R.color.nx_outline));
        float density = context.getResources().getDisplayMetrics().density;
        strokePaint.setStrokeWidth(Math.max(1f, density));
        notchHalfWidthPx =
                context.getResources().getDimensionPixelSize(R.dimen.nx_nav_notch_width) / 2f;
        notchDepthPx =
                context.getResources().getDimensionPixelSize(R.dimen.nx_nav_notch_depth);
        topGapPx =
                context.getResources().getDimensionPixelSize(R.dimen.nx_nav_notch_top_gap);
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        int width = bounds.width();
        int height = bounds.height();
        if (width <= 0 || height <= 0) {
            return;
        }
        rebuild(width, height);
        int save = canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.drawPath(bodyPath, fillPaint);
        canvas.drawPath(contourPath, strokePaint);
        canvas.restoreToCount(save);
    }

    private void rebuild(int width, int height) {
        if (width == lastWidth && height == lastHeight) {
            return;
        }
        lastWidth = width;
        lastHeight = height;
        float top = Math.min(topGapPx, height);
        float depth = Math.min(notchDepthPx, Math.max(0f, height - top));
        float half = Math.min(notchHalfWidthPx, width / 2f);
        float center = width / 2f;
        contourPath.reset();
        contourPath.moveTo(0f, top);
        contourPath.lineTo(center - half, top);
        contourPath.cubicTo(
                center - half * 0.62f, top,
                center - half * 0.30f, top + depth,
                center, top + depth);
        contourPath.cubicTo(
                center + half * 0.30f, top + depth,
                center + half * 0.62f, top,
                center + half, top);
        contourPath.lineTo(width, top);
        bodyPath.reset();
        bodyPath.addPath(contourPath);
        bodyPath.lineTo(width, height);
        bodyPath.lineTo(0f, height);
        bodyPath.close();
    }

    @Override
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        strokePaint.setAlpha(alpha);
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        strokePaint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
