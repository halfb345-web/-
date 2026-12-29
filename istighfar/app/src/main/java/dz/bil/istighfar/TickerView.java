package dz.bil.istighfar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;

/** Arabic news-style ticker: text travels left to right, so it reads in order. */
final class TickerView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String text = "";
    private float speed = 25, offset;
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

    @Override protected void onDraw(Canvas canvas) {
        int end = getWidth();
        int bar = getHeight() * 4 / 5; // status bar height
        paint.setTextSize(bar * 0.5f);
        float width = paint.measureText(text);
        if (width <= 0) return;
        long now = SystemClock.uptimeMillis();
        if (last != 0) offset = (offset + speed * Math.min(now - last, 100) / 1000f) % width;
        last = now;
        // lower than the middle, to line up with the clock
        float y = bar * 0.68f - (paint.ascent() + paint.descent()) / 2f;
        canvas.save();
        canvas.clipRect(0, 0, end, getHeight());
        for (float x = offset - width; x < end; x += width) canvas.drawText(text, x, y, paint);
        canvas.restore();
        postInvalidateDelayed(33);
    }
}
