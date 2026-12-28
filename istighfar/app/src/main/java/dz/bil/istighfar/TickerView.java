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
    private float speed = 40, offset;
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
        paint.setTextSize(getHeight() * 0.5f);
        float width = paint.measureText(text);
        if (width <= 0) return;
        long now = SystemClock.uptimeMillis();
        if (last != 0) offset = (offset + speed * Math.min(now - last, 100) / 1000f) % width;
        last = now;
        float y = getHeight() / 2f - (paint.ascent() + paint.descent()) / 2f;
        for (float x = offset - width; x < getWidth(); x += width) canvas.drawText(text, x, y, paint);
        postInvalidateDelayed(33);
    }
}
