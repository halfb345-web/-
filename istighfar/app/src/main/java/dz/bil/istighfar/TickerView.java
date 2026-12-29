package dz.bil.istighfar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/** Arabic news-style ticker: text travels left to right, so it reads in order. */
final class TickerView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String text = "";
    private float speed = 25, offset;
    private String kb = "0", used = "0", usedUnit = "MB", kbUnit = "KB/s";
    private long last;

    TickerView(Context c) {
        super(c);
        paint.setColor(0xFFFFD54F);
        paint.setShadowLayer(3, 0, 0, 0xFF000000);
    }

    void set(String t, float dpPerSecond) {
        text = t;
        speed = dpPerSecond * getResources().getDisplayMetrics().density;
        invalidate();
    }

    void meter(String speedValue, String speedUnit, String total, String totalUnit) {
        kb = speedValue;
        kbUnit = speedUnit;
        used = total;
        usedUnit = totalUnit;
        invalidate();
    }

    /** Status bar height; the view itself is a quarter taller. */
    private int barHeight() {
        return getHeight() * 4 / 5;
    }

    /** One column: value on top, unit under it. */
    private void column(Canvas c, String value, String unit, float x, float size) {
        int h = barHeight();
        paint.setTextSize(h * size);
        c.drawText(value, x, h * 0.52f, paint);
        paint.setTextSize(h * size * 0.65f);
        c.drawText(unit, x, h * 0.82f, paint);
    }

    /** Big speed, then the small daily total next to the clock. Returns the width taken. */
    private float drawMeter(Canvas c) {
        float h = barHeight();
        paint.setColor(0xFFFFFFFF);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        column(c, kb, kbUnit, getWidth() - h * 1.15f, 0.42f);
        column(c, used, usedUnit, getWidth() - h * 0.36f, 0.32f);
        paint.setColor(0xFFFFD54F);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTypeface(Typeface.DEFAULT);
        return h * 1.65f;
    }

    @Override protected void onDraw(Canvas canvas) {
        float end = getWidth() - drawMeter(canvas);
        paint.setTextSize(barHeight() * 0.5f);
        float width = paint.measureText(text);
        if (width <= 0) return;
        long now = SystemClock.uptimeMillis();
        if (last != 0) offset = (offset + speed * Math.min(now - last, 100) / 1000f) % width;
        last = now;
        // lower than the middle, so it sits on the same line as the meter
        float y = barHeight() * 0.68f - (paint.ascent() + paint.descent()) / 2f;
        canvas.save();
        canvas.clipRect(0, 0, end, getHeight());
        for (float x = offset - width; x < end; x += width) canvas.drawText(text, x, y, paint);
        canvas.restore();
        postInvalidateDelayed(33);
    }
}
