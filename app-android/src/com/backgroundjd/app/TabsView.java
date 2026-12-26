package com.backgroundjd.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * Barra de abas estilo navegador (Chrome): barra escura, aba ativa com
 * cantos superiores arredondados e base alargada fundida ao conteudo
 * (sem borda inferior), aba inativa translucida com separador fino.
 * Gemeo do TabBar.h do plugin: mesma geometria e cores relativas.
 */
public class TabsView extends View {
    public interface Listener { void onChange(int index); }

    private static final String[] LABELS = {"Gerar", "Editar MIDI", "Sobre"};
    private static final int BAR = 0xFF070B16;
    private static final int EDGE = 0xFF232A3A;
    private static final int ACCENT = 0xFF22D3EE, ACCENT2 = 0xFFA78BFA;
    private static final int TEXT = 0xFFE8ECF4, MUTED = 0xFF8B94A7;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private int selected = 0;
    private int pressed = -1;
    private Listener listener;

    public TabsView(Context context) {
        super(context);
        d = getResources().getDisplayMetrics().density;
        setContentDescription("Abas: Gerar, Editar MIDI, Sobre");
    }

    public void setListener(Listener l) { listener = l; }
    public void setSelected(int idx) {
        if (selected != idx) { selected = idx; invalidate(); }
    }
    public int getSelected() { return selected; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), (int) (48 * d));
    }

    private RectF tabRect(int i) {
        float w = getWidth(), h = getHeight();
        float tabW = Math.min((w - 16 * d) / 3f, 272 * d);
        float x = 8 * d + i * (tabW - 6 * d);   // leve sobreposicao do flare
        return new RectF(x, 6 * d, x + tabW, h);
    }

    private int tabAt(float x, float y) {
        if (tabRect(selected).contains(x, y)) return selected;
        for (int i = 0; i < 3; i++)
            if (i != selected && tabRect(i).contains(x, y)) return i;
        return -1;
    }

    /** Forma da aba: topo arredondado, base alargando com curva concava. */
    private Path tabPath(RectF r) {
        float flare = 10 * d, rad = 10 * d;
        Path p = new Path();
        p.moveTo(r.left, r.bottom);
        p.quadTo(r.left + flare, r.bottom, r.left + flare, r.bottom - flare);
        p.lineTo(r.left + flare, r.top + rad);
        p.quadTo(r.left + flare, r.top, r.left + flare + rad, r.top);
        p.lineTo(r.right - flare - rad, r.top);
        p.quadTo(r.right - flare, r.top, r.right - flare, r.top + rad);
        p.lineTo(r.right - flare, r.bottom - flare);
        p.quadTo(r.right - flare, r.bottom, r.right, r.bottom);
        p.close();
        return p;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        // barra escura atras das abas
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(BAR);
        canvas.drawRoundRect(new RectF(0, 0, w, h + 10 * d), 10 * d, 10 * d, paint);
        // linha inferior da barra (a aba ativa cobre o trecho dela)
        paint.setColor(EDGE);
        paint.setAlpha(204);
        canvas.drawRect(0, h - d, w, h, paint);
        paint.setAlpha(255);

        for (int pass = 0; pass < 2; pass++)
            for (int i = 0; i < 3; i++)
                if ((i == selected) == (pass == 1))
                    drawTab(canvas, i);
    }

    private void drawTab(Canvas canvas, int i) {
        RectF r = tabRect(i);
        boolean active = i == selected;
        if (!active) r.top += 3 * d;   // inativa um pouco mais baixa
        Path path = tabPath(r);

        paint.setStyle(Paint.Style.FILL);
        if (active) {
            // funde com o conteudo, sem borda inferior
            paint.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    0xFF1E2A4A, 0xFF141E38, Shader.TileMode.CLAMP));
            canvas.drawPath(path, paint);
            paint.setShader(null);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(d);
            paint.setColor(EDGE);
            canvas.drawPath(path, paint);
            // acento ciano->violeta no topo
            paint.setStrokeWidth(2.4f * d);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setShader(new LinearGradient(r.left, 0, r.right, 0,
                    ACCENT, ACCENT2, Shader.TileMode.CLAMP));
            canvas.drawLine(r.left + 16 * d, r.top + 1.2f * d,
                    r.right - 16 * d, r.top + 1.2f * d, paint);
            paint.setShader(null);
        } else {
            paint.setColor(pressed == i ? 0xCC1A2236 : 0x99121828);
            canvas.drawPath(path, paint);
            // separador fino na borda direita da inativa
            paint.setColor(EDGE);
            paint.setAlpha(178);
            float sx = r.right - 10 * d;
            canvas.drawRect(sx, r.top + 10 * d, sx + d, r.bottom - 10 * d, paint);
            paint.setAlpha(255);
        }

        // favicon (ponto) + rotulo, grupo centralizado
        paint.setStyle(Paint.Style.FILL);
        paint.setTextSize(14 * d);
        paint.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        float textW = paint.measureText(LABELS[i]);
        float groupW = 9 * d + 8 * d + textW;
        float gx = r.centerX() - groupW / 2f;
        float cy = r.top + r.height() / 2f + d;
        paint.setColor(active ? ACCENT : MUTED);
        if (!active) paint.setAlpha(204);
        canvas.drawCircle(gx + 4.5f * d, cy, 4.5f * d, paint);
        paint.setAlpha(255);
        paint.setColor(active ? TEXT : MUTED);
        Paint.FontMetrics fm = paint.getFontMetrics();
        canvas.drawText(LABELS[i], gx + 17 * d,
                cy - (fm.ascent + fm.descent) / 2f, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                pressed = tabAt(event.getX(), event.getY());
                invalidate();
                return pressed >= 0;
            case MotionEvent.ACTION_UP: {
                int i = tabAt(event.getX(), event.getY());
                pressed = -1;
                if (i >= 0 && i != selected) {
                    selected = i;
                    performClick();
                    if (listener != null) listener.onChange(i);
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                pressed = -1;
                invalidate();
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
