package com.backgroundjd.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Piano roll moderno: notas coloridas por camada sobre grade escura. */
public class PianoRollView extends View {
    Generator.Loop loop;
    float playhead = -1f;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    static final int[] LAYER_COLORS = {0xFFA78BFA, 0xFF22D3EE, 0xFF34D399, 0xFFF59E0B};

    public PianoRollView(Context context) {
        super(context);
        setMinimumHeight((int) (170 * getResources().getDisplayMetrics().density));
    }
    public void setLoop(Generator.Loop loop) { this.loop = loop; invalidate(); }
    public void setPlayhead(float fraction) { playhead = fraction; invalidate(); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        paint.setColor(0xFF10141F);
        canvas.drawRoundRect(new RectF(0, 0, w, h), 28, 28, paint);
        if (loop == null) return;
        int bars = loop.params.bars;
        // grade de compassos e tempos
        for (int bar = 0; bar <= bars; bar++) {
            float x = (float) bar / bars * w;
            paint.setColor(bar % bars == 0 ? 0xFF334155 : 0xFF232A3A);
            paint.setStrokeWidth(bar == 0 || bar == bars ? 3 : 2);
            canvas.drawLine(x, 8, x, h - 8, paint);
        }
        int minPitch = 127, maxPitch = 0;
        for (Generator.Track t : loop.tracks)
            for (Generator.Note n : t.notes) {
                if (n.channel == 9) continue;
                minPitch = Math.min(minPitch, n.pitch);
                maxPitch = Math.max(maxPitch, n.pitch);
            }
        if (maxPitch <= minPitch) { minPitch = 36; maxPitch = 72; }
        int range = Math.max(12, maxPitch - minPitch + 2);
        for (Generator.Track t : loop.tracks) {
            paint.setColor(LAYER_COLORS[t.layer]);
            for (Generator.Note n : t.notes) {
                float x = (float) n.start / loop.totalTicks * w;
                float nw = Math.max(4f, (float) n.dur / loop.totalTicks * w);
                float y;
                if (n.channel == 9) {
                    y = h - 14 - (n.pitch % 12) * 2f;
                } else {
                    y = h - 18 - (float) (n.pitch - minPitch + 1) / range * (h - 36);
                }
                paint.setAlpha(90 + n.vel);
                canvas.drawRoundRect(new RectF(x, y - 3, x + nw, y + 3), 4, 4, paint);
            }
        }
        paint.setAlpha(255);
        if (playhead >= 0) {
            float x = playhead * w;
            paint.setColor(0xFFFFFFFF);
            paint.setStrokeWidth(3);
            canvas.drawLine(x, 4, x, h - 4, paint);
            paint.setColor(0xFF22D3EE);
            canvas.drawCircle(x, 10, 6, paint);
        }
    }
}
