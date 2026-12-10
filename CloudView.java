package cat.mewrm.cloud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.widget.FrameLayout;

/**
 * A white cloud with a soft glow in the colour of the interface. It draws itself: the body is a rounded block with three bumps on
 * top, the glow is the same shape a few times, slightly bigger and more see-through each time, so no blur or software layer is
 * needed and it costs a handful of path draws, once per layout (the picture is kept while nothing changes).
 *
 * Children are laid out as in a normal FrameLayout inside the padding that the caller sets; the padding must leave room for
 * the glow (see glowPx) and for the bumps.
 */
final class CloudView extends FrameLayout {
    private final int glow;
    private final int fill;
    private final int rim;
    private final int layers;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path cloud = new Path();
    private final Path scratch = new Path();
    private final int glowPx;
    private final int liftPx;
    private int builtW = -1;
    private int builtH = -1;

    /**
     * @param glowColor accent of the interface
     * @param glowPx    how far the glow reaches, in pixels
     * @param layers    glow layers: 7 normally, 3 in light mode
     * @param liftPx    how high the bumps rise above the body; children must start below glowPx + liftPx
     */
    CloudView(Context c, int glowColor, int glowPx, int layers, int liftPx) {
        super(c);
        this.glow = glowColor;
        this.fill = 0xFFFFFFFF;
        this.rim = Look.alpha(glowColor, 0x66);
        this.glowPx = glowPx;
        this.liftPx = Math.max(4, liftPx);
        this.layers = Math.max(1, layers);
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(fill);
        glowPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setColor(rim);
    }

    int glowPx() {
        return glowPx;
    }

    /**
     * Builds the outline for a box: a rounded body that starts "lift" pixels below the top, and two humps
     * on top of it, so the cloud has the same height of bumps whatever its size. Everything stays inside the box.
     */
    static void shape(Path out, Path scratch, float left, float top, float w, float h, float lift) {
        out.reset();
        float lf = Math.min(lift, h * 0.45f);
        float bodyTop = top + lf;
        float bodyH = h - lf;
        RectF body = new RectF(left, bodyTop, left + w, top + h);
        out.addRoundRect(body, bodyH / 2f, bodyH / 2f, Path.Direction.CW);
        // two wide round humps on top of the pill (big circles that sink into the body, only their caps show), like the cloud icon
        float[][] bumps = {
            {0.33f, 2.2f},
            {0.64f, 3.2f},
        };
        for (int i = 0; i < bumps.length; i++) {
            float rad = Math.min(Math.min(lf * bumps[i][1], h / 2f), w * 0.27f);
            rad = Math.max(rad, lf);
            float cx = left + w * bumps[i][0];
            scratch.reset();
            scratch.addCircle(cx, top + rad, rad, Path.Direction.CW);
            try {
                out.op(scratch, Path.Op.UNION);
            } catch (Throwable t) {
                // without a union the circles are simply drawn over the body, which looks the same for a solid fill
                out.addPath(scratch);
            }
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        rebuild(w, h);
    }

    private void rebuild(int w, int h) {
        if (w <= 0 || h <= 0 || (w == builtW && h == builtH)) return;
        builtW = w;
        builtH = h;
        float g = glowPx;
        shape(cloud, scratch, g, g, Math.max(1, w - 2 * g), Math.max(1, h - 2 * g), liftPx);
        rimPaint.setStrokeWidth(Math.max(1f, getResources().getDisplayMetrics().density));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        rebuild(w, h);
        float cx = w / 2f;
        float cy = h / 2f;
        // the glow grows by the same number of pixels on every side, however wide the cloud is
        float halfW = Math.max(1f, (w - 2f * glowPx) / 2f);
        float halfH = Math.max(1f, (h - 2f * glowPx) / 2f);
        for (int i = layers; i >= 1; i--) {
            float reach = glowPx * (i / (float) layers);
            float f = 1f - (i - 1) / (float) layers;
            int a = Math.round(0x80 * f * f);
            glowPaint.setColor(Look.alpha(glow, Math.max(10, a)));
            canvas.save();
            canvas.scale(1f + reach / halfW, 1f + reach / halfH, cx, cy);
            canvas.drawPath(cloud, glowPaint);
            canvas.restore();
        }
        canvas.drawPath(cloud, fillPaint);
        canvas.drawPath(cloud, rimPaint);
    }
}
