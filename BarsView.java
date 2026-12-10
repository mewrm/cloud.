package cat.mewrm.cloud;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * A small bar chart of values (seconds): the week by day or the day by hour. Draws itself; a thin line marks the limit.
 */
final class BarsView extends View {
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private long[] values = new long[0];
    private String[] labels = new String[0];
    private int highlight = -1;
    private long limitSec = -1;
    private final float density;

    BarsView(Context c, int accent, int muted, int textColor) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        bar.setColor(accent);
        dim.setColor(muted);
        line.setColor(accent);
        line.setStrokeWidth(Math.max(1f, density));
        text.setColor(textColor);
        text.setTextSize(11 * density);
        text.setTextAlign(Paint.Align.CENTER);
    }

    void set(long[] v, String[] l, int highlightIndex, long limitSeconds) {
        values = v == null ? new long[0] : v;
        labels = l == null ? new String[0] : l;
        highlight = highlightIndex;
        limitSec = limitSeconds;
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int hh = Math.round(120 * density);
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w), hh);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int n = values.length;
        if (n == 0) return;
        float w = getWidth();
        float h = getHeight();
        float labelH = labels.length > 0 ? 16 * density : 0;
        float top = 6 * density;
        float areaH = h - labelH - top;
        long max = 1;
        for (int i = 0; i < n; i++) max = Math.max(max, values[i]);
        if (limitSec > 0) max = Math.max(max, limitSec);
        float slot = w / n;
        float bw = Math.min(slot * 0.62f, 28 * density);
        float rad = Math.min(bw / 2f, 6 * density);
        for (int i = 0; i < n; i++) {
            float cx = slot * i + slot / 2f;
            float bh = values[i] <= 0 ? 2 * density : Math.max(2 * density, areaH * values[i] / (float) max);
            r.set(cx - bw / 2f, top + areaH - bh, cx + bw / 2f, top + areaH);
            canvas.drawRoundRect(r, rad, rad, (highlight < 0 || i == highlight) ? bar : dim);
            if (i < labels.length && labels[i] != null) canvas.drawText(labels[i], cx, h - 3 * density, text);
        }
        if (limitSec > 0) {
            float y = top + areaH - areaH * limitSec / (float) max;
            canvas.drawLine(0, y, w, y, line);
        }
    }
}
