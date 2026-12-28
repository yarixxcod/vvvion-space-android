package space.vvvion.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;

/** A dimmed camera picture with a rounded window, four corners and a travelling light. Purely decorative. */
final class QrFrameView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF window = new RectF();
    private final Path dim = new Path(), corners = new Path(), clip = new Path();
    private final float d;
    private final ValueAnimator scan = ValueAnimator.ofFloat(0f, 1f);
    private float at;
    private boolean found;
    private Shader light;

    QrFrameView(Context c, boolean motion) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        scan.setDuration(1900);
        scan.setRepeatCount(ValueAnimator.INFINITE);
        scan.setRepeatMode(ValueAnimator.REVERSE);
        scan.setInterpolator(new AccelerateDecelerateInterpolator());
        scan.addUpdateListener(a -> { at = (float) a.getAnimatedValue(); invalidate(); });
        if (motion) scan.start(); else at = -1f;
    }

    void found() { found = true; stop(); invalidate(); }
    void stop() { scan.cancel(); }
    @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        float side = Math.min(Math.min(w, h) * .72f, 320 * d), r = 30 * d, arm = 34 * d;
        float x = (w - side) / 2f, y = (h - side) * .46f;
        window.set(x, y, x + side, y + side);
        dim.reset();
        dim.setFillType(Path.FillType.EVEN_ODD);
        dim.addRect(0, 0, w, h, Path.Direction.CW);
        dim.addRoundRect(window, r, r, Path.Direction.CW);
        clip.reset();
        clip.addRoundRect(window, r, r, Path.Direction.CW);
        corners.reset();
        for (int i = 0; i < 4; i++) {
            boolean right = i % 2 == 1, low = i > 1;
            float cx = right ? window.right : window.left, cy = low ? window.bottom : window.top;
            float sx = right ? -1 : 1, sy = low ? -1 : 1;
            corners.moveTo(cx, cy + sy * (r + arm));
            corners.lineTo(cx, cy + sy * r);
            corners.quadTo(cx, cy, cx + sx * r, cy);
            corners.lineTo(cx + sx * (r + arm), cy);
        }
        float band = 90 * d;
        light = new LinearGradient(0, 0, 0, band, 0x00C4B5E8, 0x66C4B5E8, Shader.TileMode.CLAMP);
    }

    @Override protected void onDraw(Canvas c) {
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x99000000);
        c.drawPath(dim, paint);
        if (at >= 0 && !found) {
            float band = 90 * d, y = window.top + at * window.height();
            int save = c.save();
            c.clipPath(clip);
            c.translate(0, y - band);
            paint.setShader(light);
            c.drawRect(window.left, 0, window.right, band, paint);
            paint.setShader(null);
            paint.setColor(0xFFC4B5E8);
            c.drawRect(window.left, band, window.right, band + 2 * d, paint);
            c.restoreToCount(save);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(5 * d);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(found ? 0xFF7FD6A8 : 0xFFFFFFFF);
        c.drawPath(corners, paint);
    }
}
