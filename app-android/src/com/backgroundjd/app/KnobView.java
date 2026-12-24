package com.backgroundjd.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.view.View;

/** Knob estilo amp sim premium: arco luminoso em gradiente, arraste vertical. */
public class KnobView extends View {
    public interface Listener { void onChange(float value); }
    String label;
    float min, max, value;
    Listener listener;
    float lastY;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public KnobView(Context context, String label, float min, float max, float value) {
        super(context);
        this.label = label; this.min = min; this.max = max; this.value = value;
        float d = getResources().getDisplayMetrics().density;
        setMinimumWidth((int) (64 * d));
        setMinimumHeight((int) (116 * d));
    }
    public float getValue() { return value; }
    public void setValue(float v) { value = Math.max(min, Math.min(max, v)); invalidate(); }
    public void setListener(Listener l) { listener = l; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), cx = w / 2f, cy = 52 * getResources().getDisplayMetrics().density, r = 42 * getResources().getDisplayMetrics().density;
        float frac = (value - min) / (max - min);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(7);
        paint.setColor(0xFF232A3A);
        canvas.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), 135, 270, false, paint);
        paint.setShader(new SweepGradient(cx, cy,
                new int[]{0xFF22D3EE, 0xFF818CF8, 0xFFA78BFA}, null));
        canvas.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), 135, 270 * frac, false, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF171D2B);
        canvas.drawCircle(cx, cy, r - 12, paint);
        paint.setColor(0xFF2A3348);
        canvas.drawCircle(cx, cy, r - 12, paint);
        paint.setColor(0xFF10141F);
        canvas.drawCircle(cx, cy, r - 16, paint);
        double angle = Math.toRadians(135 + 270 * frac);
        paint.setColor(0xFFFFFFFF);
        paint.setStrokeWidth(4);
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawLine(cx + (float) Math.cos(angle) * (r - 30),
                cy + (float) Math.sin(angle) * (r - 30),
                cx + (float) Math.cos(angle) * (r - 20),
                cy + (float) Math.sin(angle) * (r - 20), paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(0xFFE2E8F0);
        paint.setTextSize(30);
        String shown = (max - min <= 4) ? String.valueOf(Math.round(value))
                : String.valueOf(Math.round(value));
        canvas.drawText(shown, cx, cy + 10, paint);
        paint.setColor(0xFF94A3B8);
        paint.setTextSize(24);
        canvas.drawText(label, cx, getHeight() - 6, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                lastY = event.getY();
                if (getParent() != null)
                    getParent().requestDisallowInterceptTouchEvent(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                float cx = getWidth() / 2f;
                float cy = 52 * getResources().getDisplayMetrics().density;
                double ang = Math.toDegrees(Math.atan2(event.getY() - cy, event.getX() - cx));
                double frac = (ang - 135 + 360) % 360 / 270.0;
                if (frac > 1) frac = (ang > 90) ? 0 : 1;
                value = (float) (min + frac * (max - min));
                if (max - min <= 4) value = Math.round(value);
                invalidate();
                if (listener != null) listener.onChange(value);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null)
                    getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return super.onTouchEvent(event);
    }
}
