package com.drdisagree.glasslayer.xposed.systemui.oneui.player;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.CornerPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Custom vector canvas drawables for the ColorOS 16/17 and iOS 26/27 media transport icons,
 * AirPlay/Output icon, Star icon, and Album Art placeholder.
 */
public final class MediaVectorIcons {

    public static Drawable playPause(final int color, final boolean isPlaying) {
        return new BaseIconDrawable(color) {
            @Override
            protected void drawIcon(Canvas c, Rect b, Paint p) {
                float w = b.width();
                float h = b.height();
                float cx = b.exactCenterX();
                float cy = b.exactCenterY();
                p.setStyle(Paint.Style.FILL);

                if (isPlaying) {
                    // Crisp ColorOS/Apple rounded pause capsules: ||
                    float barW = w * 0.18f;
                    float barH = h * 0.64f;
                    float gap = w * 0.15f;
                    float r = barW * 0.48f;
                    RectF left = new RectF(cx - gap / 2f - barW, cy - barH / 2f, cx - gap / 2f, cy + barH / 2f);
                    RectF right = new RectF(cx + gap / 2f, cy - barH / 2f, cx + gap / 2f + barW, cy + barH / 2f);
                    c.drawRoundRect(left, r, r, p);
                    c.drawRoundRect(right, r, r, p);
                } else {
                    // Smooth rounded Apple/ColorOS play triangle
                    float size = Math.min(w, h) * 0.68f;
                    Path path = new Path();
                    float x1 = cx - size * 0.34f;
                    float y1 = cy - size * 0.48f;
                    float x2 = cx + size * 0.50f;
                    float y2 = cy;
                    float x3 = cx - size * 0.34f;
                    float y3 = cy + size * 0.48f;
                    path.moveTo(x1, y1);
                    path.lineTo(x2, y2);
                    path.lineTo(x3, y3);
                    path.close();
                    p.setPathEffect(new CornerPathEffect(Math.max(2f, w * 0.10f)));
                    c.drawPath(path, p);
                    p.setPathEffect(null);
                }
            }
        };
    }

    public static Drawable prevSkip(final int color, final boolean isColorOS) {
        return new BaseIconDrawable(color) {
            @Override
            protected void drawIcon(Canvas c, Rect b, Paint p) {
                float w = b.width();
                float h = b.height();
                float cx = b.exactCenterX();
                float cy = b.exactCenterY();
                p.setStyle(Paint.Style.FILL);

                if (isColorOS) {
                    // ColorOS style: |< (vertical pill bar + rounded left triangle)
                    float barW = w * 0.12f;
                    float barH = h * 0.56f;
                    float leftX = cx - w * 0.30f;
                    RectF bar = new RectF(leftX, cy - barH / 2f, leftX + barW, cy + barH / 2f);
                    c.drawRoundRect(bar, barW / 2f, barW / 2f, p);

                    Path tri = new Path();
                    tri.moveTo(leftX + barW + w * 0.02f, cy);
                    tri.lineTo(cx + w * 0.30f, cy - barH / 2f);
                    tri.lineTo(cx + w * 0.30f, cy + barH / 2f);
                    tri.close();
                    p.setPathEffect(new CornerPathEffect(Math.max(1.5f, w * 0.08f)));
                    c.drawPath(tri, p);
                    p.setPathEffect(null);
                } else {
                    // iOS style: << (double left triangles)
                    float triW = w * 0.34f;
                    float triH = h * 0.52f;
                    Path t1 = new Path();
                    t1.moveTo(cx - triW, cy);
                    t1.lineTo(cx, cy - triH / 2f);
                    t1.lineTo(cx, cy + triH / 2f);
                    t1.close();
                    c.drawPath(t1, p);

                    Path t2 = new Path();
                    t2.moveTo(cx - w * 0.02f, cy);
                    t2.lineTo(cx + triW, cy - triH / 2f);
                    t2.lineTo(cx + triW, cy + triH / 2f);
                    t2.close();
                    c.drawPath(t2, p);
                }
            }
        };
    }

    public static Drawable nextSkip(final int color, final boolean isColorOS) {
        return new BaseIconDrawable(color) {
            @Override
            protected void drawIcon(Canvas c, Rect b, Paint p) {
                float w = b.width();
                float h = b.height();
                float cx = b.exactCenterX();
                float cy = b.exactCenterY();
                p.setStyle(Paint.Style.FILL);

                if (isColorOS) {
                    // ColorOS style: >| (rounded right triangle + vertical pill bar)
                    float barW = w * 0.12f;
                    float barH = h * 0.56f;
                    float rightX = cx + w * 0.30f;
                    RectF bar = new RectF(rightX - barW, cy - barH / 2f, rightX, cy + barH / 2f);
                    c.drawRoundRect(bar, barW / 2f, barW / 2f, p);

                    Path tri = new Path();
                    tri.moveTo(rightX - barW - w * 0.02f, cy);
                    tri.lineTo(cx - w * 0.30f, cy - barH / 2f);
                    tri.lineTo(cx - w * 0.30f, cy + barH / 2f);
                    tri.close();
                    p.setPathEffect(new CornerPathEffect(Math.max(1.5f, w * 0.08f)));
                    c.drawPath(tri, p);
                    p.setPathEffect(null);
                } else {
                    // iOS style: >> (double right triangles)
                    float triW = w * 0.34f;
                    float triH = h * 0.52f;
                    Path t1 = new Path();
                    t1.moveTo(cx + w * 0.02f, cy);
                    t1.lineTo(cx - triW, cy - triH / 2f);
                    t1.lineTo(cx - triW, cy + triH / 2f);
                    t1.close();
                    c.drawPath(t1, p);

                    Path t2 = new Path();
                    t2.moveTo(cx + triW, cy);
                    t2.lineTo(cx, cy - triH / 2f);
                    t2.lineTo(cx, cy + triH / 2f);
                    t2.close();
                    c.drawPath(t2, p);
                }
            }
        };
    }

    public static Drawable airplayOutput(final int color) {
        return new BaseIconDrawable(color) {
            @Override
            protected void drawIcon(Canvas c, Rect b, Paint p) {
                float w = b.width();
                float h = b.height();
                float cx = b.exactCenterX();
                float cy = b.exactCenterY() - h * 0.04f;

                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(3f, w * 0.075f));
                p.setStrokeCap(Paint.Cap.ROUND);

                float r1 = w * 0.20f;
                float r2 = w * 0.34f;
                RectF oval1 = new RectF(cx - r1, cy - r1, cx + r1, cy + r1);
                RectF oval2 = new RectF(cx - r2, cy - r2, cx + r2, cy + r2);
                c.drawArc(oval1, 140f, 260f, false, p);
                c.drawArc(oval2, 135f, 270f, false, p);

                p.setStyle(Paint.Style.FILL);
                Path tri = new Path();
                tri.moveTo(cx, cy + h * 0.05f);
                tri.lineTo(cx - w * 0.20f, cy + h * 0.38f);
                tri.lineTo(cx + w * 0.20f, cy + h * 0.38f);
                tri.close();
                p.setPathEffect(new CornerPathEffect(Math.max(1.2f, w * 0.05f)));
                c.drawPath(tri, p);
                p.setPathEffect(null);
            }
        };
    }

    private static abstract class BaseIconDrawable extends Drawable {
        protected final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        BaseIconDrawable(int color) {
            paint.setColor(color);
        }

        protected abstract void drawIcon(Canvas c, Rect bounds, Paint p);

        @Override
        public void draw(Canvas canvas) {
            drawIcon(canvas, getBounds(), paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
