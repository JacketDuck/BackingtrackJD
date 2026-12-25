package com.backgroundjd.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Editor de MIDI (aba "Editar MIDI"): piano roll editavel, identico ao
 *  MidiEditor do plugin. Arrastar move (tempo+pitch, snap semicolcheia/
 *  semitom), borda direita altera duracao, toque duplo adiciona nota na
 *  camada selecionada, Apagar remove a selecionada, Desfazer volta (pilha). */
public class MidiEditorView extends View {
    public interface Listener {
        void onEdited(Generator.Loop loop);
        default void onPreviewNote(int pitch, int channel, int velocity) {}
    }

    static final int SNAP = 120; // semicolcheia (PPQ 480)
    static final int[] LAYER_COLORS = PianoRollView.LAYER_COLORS;
    static final int[] DRUM_PIECES = {36, 38, 42, 46};

    Generator.Loop loop;
    int layerFilter = -1; // -1 Todas, 0..3 camada
    int selTrack = -1, selNote = -1;
    final List<Generator.Loop> undoStack = new ArrayList<>();
    Listener listener;
    float playhead = -1f;
    final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    final GestureDetector gestures;

    // estado do arrasto
    int dragMode = 0; // 0 nenhum, 1 mover, 2 redimensionar
    float downX, downY;
    int origStart, origPitch, origDur, startTickAtDown, startPitchAtDown;
    boolean dragChanged;

    public MidiEditorView(Context context) {
        super(context);
        setMinimumHeight((int) (420 * getResources().getDisplayMetrics().density));
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDoubleTap(MotionEvent e) {
                addNoteAt(e.getX(), e.getY());
                return true;
            }
        });
    }

    public void setLoop(Generator.Loop loop) { this.loop = loop; selTrack = selNote = -1; computeRange(); invalidate(); }
    public void setLayerFilter(int layer) { layerFilter = layer; selTrack = selNote = -1; computeRange(); invalidate(); }
    int rangeLo = 36, rangeHi = 72, zoom = 1, viewStart = 0;
    float panStartX; int panStartView;
    int viewTicks() { return Math.max(480, (loop == null ? 480 : loop.totalTicks) / zoom); }
    public void setZoom(int z) {
        zoom = Math.max(1, Math.min(4, z));
        if (loop != null) viewStart = Math.max(0, Math.min(
                Math.max(0, loop.totalTicks - viewTicks()), viewStart));
        invalidate();
    }
    void computeRange() {
        if (layerFilter == 3) { rangeLo = 34; rangeHi = 48; return; }
        int lo = 127, hi = 0;
        if (loop != null) for (Generator.Track t : loop.tracks) {
            if (layerFilter >= 0 && t.layer != layerFilter) continue;
            for (Generator.Note n : t.notes) if (n.channel != 9) {
                lo = Math.min(lo, n.pitch); hi = Math.max(hi, n.pitch);
            }
        }
        if (hi <= lo) { lo = 36; hi = 72; }
        lo -= 6; hi += 6;
        if (hi - lo < 24) { int mid = (lo + hi) / 2; lo = mid - 12; hi = mid + 12; }
        rangeLo = Math.max(0, lo); rangeHi = Math.min(127, hi);
    }
    public void setPlayhead(float f) { playhead = f; invalidate(); }
    public boolean hasSelection() { return selTrack >= 0 && selNote >= 0; }
    public boolean canUndo() { return !undoStack.isEmpty(); }

    static Generator.Loop copyLoop(Generator.Loop src) {
        Generator.Loop out = new Generator.Loop();
        out.params = src.params;
        out.totalTicks = src.totalTicks;
        for (Generator.Track t : src.tracks) {
            Generator.Track nt = new Generator.Track(t.name, t.layer);
            for (Generator.Note n : t.notes) {
                Generator.Note nn = new Generator.Note(n.start, n.dur, n.pitch, n.vel, n.channel);
                nn.bend = n.bend;
                nt.notes.add(nn);
            }
            out.tracks.add(nt);
        }
        return out;
    }
    void pushUndo() {
        undoStack.add(copyLoop(loop));
        if (undoStack.size() > 50) undoStack.remove(0);
    }
    void commit() {
        if (listener != null) listener.onEdited(loop);
        invalidate();
    }
    public void deleteSelected() {
        if (!hasSelection() || loop == null) return;
        pushUndo();
        List<Generator.Note> notes = loop.tracks.get(selTrack).notes;
        if (selNote < notes.size()) notes.remove(selNote);
        selTrack = selNote = -1;
        commit();
    }
    public void undo() {
        if (undoStack.isEmpty()) return;
        loop = undoStack.remove(undoStack.size() - 1);
        selTrack = selNote = -1;
        commit();
    }

    // ---- geometria (mesmas regras do plugin) ----
    float gutter() { return 38 * getResources().getDisplayMetrics().density; }
    RectF gridArea() {
        RectF b = new RectF(gutter(), 2, getWidth() - 2, getHeight() - 2);
        if (layerFilter < 0) b.bottom -= b.height() * 0.18f; // faixa bateria
        return b;
    }
    RectF drumArea() {
        float h = getHeight() - 4;
        return new RectF(gutter(), 2 + h * 0.82f, getWidth() - 2, getHeight() - 2);
    }
int[] pitchRange() { return new int[]{rangeLo, rangeHi}; }  // faixa estavel
    float tickToX(int tick) {
        RectF a = gridArea();
        return a.left + a.width() * (tick - viewStart) / viewTicks();
    }
    int xToTick(float x) {
        RectF a = gridArea();
        return viewStart + Math.round((x - a.left) / a.width() * viewTicks());
    }
    float pitchToY(int pitch, RectF area, int lo, int hi) {
        float rowH = area.height() / (hi - lo + 1);
        return area.top + (hi - pitch) * rowH;
    }
    int yToPitch(float y, RectF area, int lo, int hi) {
        float rowH = area.height() / (hi - lo + 1);
        int p = hi - (int) Math.floor((y - area.top) / rowH);
        return Math.max(lo, Math.min(hi, p));
    }
    RectF noteRect(int trackIdx, Generator.Note n) {
        Generator.Track track = loop.tracks.get(trackIdx);
        float x = tickToX(n.start);
        float w = Math.max(4f, tickToX(n.start + n.dur) - x);
        if (track.layer == 3 && layerFilter < 0) {
            RectF a = drumArea();
            float rowH = a.height() / 15f;
            float y = pitchToY(n.pitch, a, 34, 48);
            return new RectF(x, y + 1, x + w, y + 1 + Math.max(4f, rowH - 2));
        }
        int[] range = pitchRange();
        RectF a = gridArea();
        float rowH = a.height() / (range[1] - range[0] + 1);
        float y = pitchToY(n.pitch, a, range[0], range[1]);
        return new RectF(x, y + 1, x + w, y + 1 + Math.max(5f, rowH - 2));
    }
    boolean editable(int trackIdx) {
        return layerFilter < 0 || loop.tracks.get(trackIdx).layer == layerFilter;
    }
    int[] hitTest(float x, float y) { // {track, note, resize?1:0} ou null
        if (loop == null) return null;
        for (int ti = loop.tracks.size() - 1; ti >= 0; ti--) {
            if (!editable(ti)) continue;
            List<Generator.Note> notes = loop.tracks.get(ti).notes;
            for (int ni = notes.size() - 1; ni >= 0; ni--) {
                RectF r = noteRect(ti, notes.get(ni));
                float d = getResources().getDisplayMetrics().density;
                RectF hit = new RectF(r.left - 5 * d, r.top - 7 * d, r.right + 5 * d, r.bottom + 7 * d);
                if (hit.contains(x, y)) {
boolean resize = r.width() > 18 * d && x > r.right - 14 * d;
                    return new int[]{ti, ni, resize ? 1 : 0};
                }
            }
        }
        return null;
    }
    static int nearestDrumPitch(int pitch) {
        int best = DRUM_PIECES[0];
        for (int p : DRUM_PIECES) if (Math.abs(p - pitch) < Math.abs(best - pitch)) best = p;
        return best;
    }
    int ensureTrack(int layer) {
        for (int i = 0; i < loop.tracks.size(); i++)
            if (loop.tracks.get(i).layer == layer) return i;
        String[] names = {"Melodia", "Acordes", "Baixo", "Bateria"};
        loop.tracks.add(new Generator.Track(names[layer], layer));
        return loop.tracks.size() - 1;
    }
    void addNoteAt(float x, float y) {
        if (loop == null || hitTest(x, y) != null) return;
        int layer = layerFilter < 0 ? 0 : layerFilter;
        if (layerFilter < 0 && y >= drumArea().top) layer = 3;
        pushUndo();
        int ti = ensureTrack(layer);
        int start = Math.max(0, Math.min(loop.totalTicks - SNAP,
                Math.round(xToTick(x) / (float) SNAP) * SNAP));
        Generator.Note n;
        if (layer == 3) {
            RectF a = layerFilter < 0 ? drumArea() : gridArea();
            n = new Generator.Note(start, SNAP, nearestDrumPitch(yToPitch(y, a, 34, 48)), 90, 9);
        } else {
            int[] range = pitchRange();
            n = new Generator.Note(start, Generator.PPQ, yToPitch(y, gridArea(), range[0], range[1]), 90, layer);
        }
        loop.tracks.get(ti).notes.add(n);
        selTrack = ti; selNote = loop.tracks.get(ti).notes.size() - 1;
        if (listener != null) listener.onPreviewNote(n.pitch, n.channel, n.vel);
        commit();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (loop == null) return super.onTouchEvent(e);
        getParent().requestDisallowInterceptTouchEvent(true);
        gestures.onTouchEvent(e);
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                downX = e.getX(); downY = e.getY();
                dragChanged = false;
                int[] hit = hitTest(e.getX(), e.getY());
                if (hit != null) {
                    selTrack = hit[0]; selNote = hit[1];
                    dragMode = hit[2] == 1 ? 2 : 1;
                    Generator.Note n = loop.tracks.get(selTrack).notes.get(selNote);
                    origStart = n.start; origPitch = n.pitch; origDur = n.dur;
                    if (listener != null) listener.onPreviewNote(n.pitch, n.channel, n.vel);
                    startTickAtDown = xToTick(e.getX());
                    boolean drumStrip = loop.tracks.get(selTrack).layer == 3 && layerFilter < 0;
                    int[] range = pitchRange();
                    startPitchAtDown = drumStrip ? yToPitch(e.getY(), drumArea(), 34, 48)
                            : yToPitch(e.getY(), gridArea(), range[0], range[1]);
                } else {
                    selTrack = selNote = -1;
                    dragMode = 0;
                    panStartX = e.getX(); panStartView = viewStart;
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (dragMode == 0) {  // arrastar vazio = pan do zoom
                    if (zoom > 1 && loop != null) {
                        RectF a = gridArea();
                        int dt = Math.round((panStartX - e.getX()) / a.width() * viewTicks());
                        viewStart = Math.max(0, Math.min(
                                Math.max(0, loop.totalTicks - viewTicks()), panStartView + dt));
                        invalidate();
                    }
                    return true;
                }
                if (!hasSelection()) return true;
                Generator.Note n = loop.tracks.get(selTrack).notes.get(selNote);
                int dTick = xToTick(e.getX()) - startTickAtDown;
                if (dragMode == 1) {
                    int newStart = Math.max(0, Math.min(loop.totalTicks - SNAP,
                            Math.round((origStart + dTick) / (float) SNAP) * SNAP));
                    boolean drumStrip = loop.tracks.get(selTrack).layer == 3 && layerFilter < 0;
                    int[] range = pitchRange();
                    int curPitch = drumStrip ? yToPitch(e.getY(), drumArea(), 34, 48)
                            : yToPitch(e.getY(), gridArea(), range[0], range[1]);
                    int newPitch = Math.max(0, Math.min(127, origPitch + (curPitch - startPitchAtDown)));
                    if (loop.tracks.get(selTrack).layer == 3) newPitch = nearestDrumPitch(newPitch);
                    if (!dragChanged && (newStart != n.start || newPitch != n.pitch)) pushUndo();
                    if (newPitch != n.pitch && listener != null)
                        listener.onPreviewNote(newPitch, n.channel, n.vel);
                    if (newStart != n.start || newPitch != n.pitch) {
                        dragChanged = true; n.start = newStart; n.pitch = newPitch; commit();
                    }
                } else {
                    int newDur = Math.max(SNAP, Math.round((origDur + dTick) / (float) SNAP) * SNAP);
                    newDur = Math.min(newDur, loop.totalTicks - n.start);
                    if (!dragChanged && newDur != n.dur) pushUndo();
                    if (newDur != n.dur) { dragChanged = true; n.dur = newDur; commit(); }
                }
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                if (dragMode != 0 && dragChanged) commit();
                dragMode = 0; dragChanged = false;
                return true;
            }
        }
        return true;
    }

    static boolean isBlackKey(int pitch) {
        int p = ((pitch % 12) + 12) % 12;
        return p == 1 || p == 3 || p == 6 || p == 8 || p == 10;
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth(), h = getHeight();
        paint.setColor(0xFF151923);
        canvas.drawRoundRect(new RectF(0, 0, w, h), 20, 20, paint);
        paint.setColor(0xFF232A3A);
        paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2);
        canvas.drawRoundRect(new RectF(1, 1, w - 1, h - 1), 20, 20, paint);
        paint.setStyle(Paint.Style.FILL);
        if (loop == null || loop.totalTicks <= 0) return;

        int[] range = pitchRange();
        int lo = range[0], hi = range[1];
        RectF area = gridArea();
        float rowH = area.height() / (hi - lo + 1);
        float density = getResources().getDisplayMetrics().density;
        paint.setTextSize(10 * density);
        for (int p = lo; p <= hi; p++) {
            float y = pitchToY(p, area, lo, hi);
            if (layerFilter != 3 && isBlackKey(p)) {
                paint.setColor(0xFF0D1119);
                canvas.drawRect(area.left, y, area.right, y + rowH, paint);
            }
            paint.setColor(p % 12 == 0 ? 0xFF334155 : 0xFF1C2230);
            paint.setStrokeWidth(1);
            canvas.drawLine(area.left, y + rowH, area.right, y + rowH, paint);
            if (p % 12 == 0) {
                paint.setColor(0xFF8B94A7);
                String label = "C" + (p / 12 - 1);
                canvas.drawText(label, gutter() - 4 * density - paint.measureText(label),
                        y + Math.max(10 * density, rowH) - 2, paint);
            }
        }
        if (layerFilter == 3) {
            paint.setColor(0xFF8B94A7);
            Object[][] pieces = {{46, "Aberto"}, {42, "Chimbal"}, {38, "Caixa"}, {36, "Bumbo"}};
            for (Object[] pc : pieces) {
                float y = pitchToY((Integer) pc[0], area, lo, hi);
                String label = (String) pc[1];
                canvas.drawText(label, gutter() - 2 * density - paint.measureText(label),
                        y + Math.max(10 * density, rowH) - 2, paint);
            }
        }
        int barTicks = loop.totalTicks / Math.max(1, loop.params.bars);
        for (int t = 0; t <= loop.totalTicks; t += SNAP) {
            float x = tickToX(t);
            boolean bar = barTicks > 0 && t % barTicks == 0;
            boolean beat = t % Generator.PPQ == 0;
            paint.setColor(bar ? 0xFF334155 : beat ? 0xFF232A3A : 0xFF171D2B);
            paint.setStrokeWidth(bar ? 2 : 1);
            canvas.drawLine(x, 4, x, h - 4, paint);
            if (bar && t < loop.totalTicks) {
                paint.setColor(0xFF8B94A7);
                canvas.drawText(String.valueOf(t / barTicks + 1), x + 3 * density, 12 * density, paint);
            }
        }
        if (layerFilter < 0) {
            paint.setColor(0xFF8B94A7);
            String label = "Bateria";
            canvas.drawText(label, gutter() - 2 * density - paint.measureText(label),
                    drumArea().top + 12 * density, paint);
        }
        for (int ti = 0; ti < loop.tracks.size(); ti++) {
            Generator.Track track = loop.tracks.get(ti);
            boolean dim = !editable(ti);
            for (int ni = 0; ni < track.notes.size(); ni++) {
                Generator.Note n = track.notes.get(ni);
                RectF r = noteRect(ti, n);
                paint.setColor(LAYER_COLORS[track.layer]);
                paint.setAlpha(dim ? 46 : (int) (115 + 140f * n.vel / 127f));
                canvas.drawRoundRect(r, 6, 6, paint);
                if (ti == selTrack && ni == selNote) {
                    paint.setAlpha(255);
                    paint.setColor(Color.WHITE);
                    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(3);
                    canvas.drawRoundRect(new RectF(r.left - 1, r.top - 1, r.right + 1, r.bottom + 1), 6, 6, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawRect(r.right - 3 * density, r.top, r.right, r.bottom, paint);
                }
            }
        }
        paint.setAlpha(255);
        if (playhead >= 0) {
            float x = tickToX((int) (playhead * loop.totalTicks));
            paint.setColor(0xB3FFFFFF);
            paint.setStrokeWidth(2);
            canvas.drawLine(x, 4, x, h - 4, paint);
        }
    }
}
