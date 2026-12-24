package com.backgroundjd.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** Chave seletora estilo Stratocaster: slot com alavanca e ponta branca. */
public class BladeSwitchView extends View {
    public interface Listener { void onChange(boolean on); }
    boolean on;
    boolean enabledSwitch;
    Listener listener;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public BladeSwitchView(Context context) {
        super(context);
        float d = getResources().getDisplayMetrics().density;
        setMinimumWidth((int) (92 * d));
        setMinimumHeight((int) (64 * d));
    }
    public void setListener(Listener l) { listener = l; }
    public void setOn(boolean v) { if (v && !enabledSwitch) return; on = v; invalidate(); if (listener != null) listener.onChange(on); }
    public void setEnabledSwitch(boolean e) {
        enabledSwitch = e;
        if (!e && on) { on = false; if (listener != null) listener.onChange(false); }
        setAlpha(e ? 1f : 0.35f);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        float cx = w / 2f;
        // placa
        paint.setColor(0xFF171D2B);
        canvas.drawRoundRect(new RectF(4, 4, w - 4, h - 4), 18, 18, paint);
        // slot
        paint.setColor(0xFF05070D);
        canvas.drawRoundRect(new RectF(cx - 5, 12, cx + 5, h - 24), 5, 5, paint);
        // posicoes
        paint.setColor(0xFF475569);
        for (int i = 0; i < 5; i++) {
            float y = 16 + i * (h - 40) / 4f;
            canvas.drawCircle(cx - 16, y, 3, paint);
            canvas.drawCircle(cx + 16, y, 3, paint);
        }
        // alavanca: cima = HYPER ligado, baixo = desligado
        float leverY = on ? 16 : h - 40;
        paint.setColor(0xFFCBD5E1);
        paint.setStrokeWidth(6);
        paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(cx, h / 2f - 6, cx, leverY, paint);
        // ponta branca estilo Strat
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(on ? 0xFFF472B6 : 0xFFF8FAFC);
        canvas.drawRoundRect(new RectF(cx - 11, leverY - 9, cx + 11, leverY + 9), 9, 9, paint);
        // rotulo
        paint.setColor(on ? 0xFFF472B6 : 0xFF94A3B8);
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(26);
        canvas.drawText("HYPER", cx, h - 4, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (!enabledSwitch) return false;
        if (event.getAction() == MotionEvent.ACTION_DOWN
                || event.getAction() == MotionEvent.ACTION_MOVE) {
            boolean newOn = event.getY() < getHeight() / 2f;
            if (newOn != on) {
                on = newOn;
                invalidate();
                if (listener != null) listener.onChange(on);
            }
            return true;
        }
        return super.onTouchEvent(event);
    }
}
