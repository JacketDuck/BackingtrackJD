#include "MidiEditor.h"
#include <cmath>

using namespace backgroundjd;

namespace {
const juce::Colour kLayerColours[4] = { juce::Colour(0xffa78bfa), juce::Colour(0xff22d3ee),
                                        juce::Colour(0xff34d399), juce::Colour(0xfff59e0b) };
constexpr float kGutter = 38.0f;  // teclado a esquerda
bool isBlackKey(int pitch) { int p = ((pitch % 12) + 12) % 12; return p == 1 || p == 3 || p == 6 || p == 8 || p == 10; }
} // namespace

juce::Rectangle<float> MidiEditor::gridArea() const
{
    auto b = getLocalBounds().toFloat().reduced(2.0f);
    b.removeFromLeft(kGutter);
    if (layerFilter_ < 0) b.removeFromBottom(b.getHeight() * 0.18f);  // faixa bateria
    return b;
}
juce::Rectangle<float> MidiEditor::drumArea() const
{
    auto b = getLocalBounds().toFloat().reduced(2.0f);
    b.removeFromLeft(kGutter);
    return b.removeFromBottom(b.getHeight() * 0.18f);
}
void MidiEditor::computeRange()
{
    if (layerFilter_ == 3) { rangeLo_ = 34; rangeHi_ = 48; return; }
    int lo = 127, hi = 0;
    for (auto& t : loop_.tracks) {
        if (layerFilter_ >= 0 && (int)t.layer != layerFilter_) continue;
        for (auto& n : t.notes) if (n.channel != 9) {
            lo = juce::jmin(lo, n.pitch); hi = juce::jmax(hi, n.pitch);
        }
    }
    if (hi <= lo) { lo = 36; hi = 72; }
    lo -= 6; hi += 6;
    if (hi - lo < 24) { int mid = (lo + hi) / 2; lo = mid - 12; hi = mid + 12; }
    rangeLo_ = juce::jmax(0, lo); rangeHi_ = juce::jmin(127, hi);
}
void MidiEditor::pitchRange(int& lo, int& hi) const { lo = rangeLo_; hi = rangeHi_; }
float MidiEditor::tickToX(int tick) const
{
    auto a = gridArea();
    return a.getX() + a.getWidth() * (float)(tick - viewStart_) / (float)viewTicks();
}
int MidiEditor::xToTick(float x) const
{
    auto a = gridArea();
    return viewStart_ + (int)std::lround((x - a.getX()) / a.getWidth() * (float)viewTicks());
}
float MidiEditor::pitchToY(int pitch, juce::Rectangle<float> area, int lo, int hi) const
{
    float rowH = area.getHeight() / (float)(hi - lo + 1);
    return area.getY() + (float)(hi - pitch) * rowH;
}
int MidiEditor::yToPitch(float y, juce::Rectangle<float> area, int lo, int hi) const
{
    float rowH = area.getHeight() / (float)(hi - lo + 1);
    return juce::jlimit(lo, hi, hi - (int)std::floor((y - area.getY()) / rowH));
}
juce::Rectangle<float> MidiEditor::noteRect(int trackIdx, const Note& n) const
{
    auto& track = loop_.tracks[(size_t)trackIdx];
    float x = tickToX(n.startTick);
    float w = juce::jmax(4.0f, tickToX(n.startTick + n.durationTicks) - x);
    if ((int)track.layer == 3 && layerFilter_ < 0) {
        auto a = drumArea();
        float rowH = a.getHeight() / 15.0f;
        float y = pitchToY(n.pitch, a, 34, 48);
        return {x, y + 1.0f, w, juce::jmax(4.0f, rowH - 2.0f)};
    }
    int lo, hi; pitchRange(lo, hi);
    auto a = gridArea();
    float rowH = a.getHeight() / (float)(hi - lo + 1);
    float y = pitchToY(n.pitch, a, lo, hi);
    return {x, y + 1.0f, w, juce::jmax(5.0f, rowH - 2.0f)};
}
bool MidiEditor::hitTest(juce::Point<float> pos, int& trackIdx, int& noteIdx, bool& onResizeEdge) const
{
    for (int ti = (int)loop_.tracks.size() - 1; ti >= 0; --ti) {
        if (!editable(ti)) continue;
        auto& notes = loop_.tracks[(size_t)ti].notes;
        for (int ni = (int)notes.size() - 1; ni >= 0; --ni) {
            auto r = noteRect(ti, notes[(size_t)ni]);
            if (r.expanded(5.0f, 7.0f).contains(pos)) {
                trackIdx = ti; noteIdx = ni;
                onResizeEdge = r.getWidth() > 18.0f && pos.x > r.getRight() - 14.0f;
                return true;
            }
        }
    }
    return false;
}
int MidiEditor::ensureTrack(int layer)
{
    for (int i = 0; i < (int)loop_.tracks.size(); ++i)
        if ((int)loop_.tracks[(size_t)i].layer == layer) return i;
    static const char* names[4] = {"Melodia", "Acordes", "Baixo", "Bateria"};
    Track t; t.name = names[layer]; t.layer = (Layer)layer;
    loop_.tracks.push_back(std::move(t));
    return (int)loop_.tracks.size() - 1;
}

void MidiEditor::paint(juce::Graphics& g)
{
    auto bounds = getLocalBounds().toFloat();
    g.setColour(bjd::panel);
    g.fillRoundedRectangle(bounds, 10.0f);
    g.setColour(bjd::panelEdge);
    g.drawRoundedRectangle(bounds.reduced(0.5f), 10.0f, 1.0f);
    if (loop_.totalTicks <= 0) return;

    int lo, hi; pitchRange(lo, hi);
    auto area = gridArea();
    float rowH = area.getHeight() / (float)(hi - lo + 1);
    // linhas de pitch (teclas pretas mais escuras) + rotulos Do
    for (int p = lo; p <= hi; ++p) {
        float y = pitchToY(p, area, lo, hi);
        if (layerFilter_ != 3 && isBlackKey(p)) {
            g.setColour(juce::Colour(0xff0d1119));
            g.fillRect(area.getX(), y, area.getWidth(), rowH);
        }
        g.setColour(bjd::panelEdge.withAlpha(p % 12 == 0 ? 0.9f : 0.35f));
        g.drawHorizontalLine((int)(y + rowH), area.getX(), area.getRight());
        if (p % 12 == 0) {
            g.setColour(bjd::muted);
            g.setFont(juce::FontOptions().withHeight(10.0f));
            g.drawText("C" + juce::String(p / 12 - 1), 2, (int)y, (int)kGutter - 4,
                       (int)juce::jmax(10.0f, rowH), juce::Justification::centredRight);
        }
    }
    if (layerFilter_ == 3) {
        g.setColour(bjd::muted);
        g.setFont(juce::FontOptions().withHeight(10.0f));
        const std::pair<int, const char*> pieces[4] = {{46,"Aberto"},{42,"Chimbal"},{38,"Caixa"},{36,"Bumbo"}};
        for (auto& pc : pieces)
            g.drawText(pc.second, 0, (int)pitchToY(pc.first, area, lo, hi), (int)kGutter - 2,
                       (int)juce::jmax(10.0f, rowH), juce::Justification::centredRight);
    }
    // grade de tempo: semicolcheia leve, tempo medio, compasso forte
    int barTicks = loop_.totalTicks / juce::jmax(1, loop_.params.bars);
    auto full = getLocalBounds().toFloat().reduced(2.0f);
    full.removeFromLeft(kGutter);
    for (int t = 0; t <= loop_.totalTicks; t += kSnap) {
        float x = tickToX(t);
        bool bar = barTicks > 0 && t % barTicks == 0;
        bool beat = t % kPpq == 0;
        g.setColour(bjd::panelEdge.withAlpha(bar ? 1.0f : beat ? 0.55f : 0.22f));
        g.drawVerticalLine((int)x, full.getY() + 2, full.getBottom() - 2);
        if (bar && t < loop_.totalTicks) {
            g.setColour(bjd::muted);
            g.setFont(juce::FontOptions().withHeight(10.0f));
            g.drawText(juce::String(t / barTicks + 1), (int)x + 3, (int)full.getY() + 2, 20, 12,
                       juce::Justification::topLeft);
        }
    }
    if (layerFilter_ < 0) {  // rotulo da faixa de bateria
        g.setColour(bjd::muted);
        g.setFont(juce::FontOptions().withHeight(10.0f));
        g.drawText("Bateria", 0, (int)drumArea().getY(), (int)kGutter - 2, 14,
                   juce::Justification::centredRight);
    }
    // notas
    for (int ti = 0; ti < (int)loop_.tracks.size(); ++ti) {
        auto& track = loop_.tracks[(size_t)ti];
        bool dim = !editable(ti);
        for (int ni = 0; ni < (int)track.notes.size(); ++ni) {
            auto& n = track.notes[(size_t)ni];
            auto r = noteRect(ti, n);
            auto col = kLayerColours[(int)track.layer];
            g.setColour(col.withAlpha(dim ? 0.18f : 0.45f + 0.5f * n.velocity / 127.0f));
            g.fillRoundedRectangle(r, 3.0f);
            if (ti == selTrack_ && ni == selNote_) {
                g.setColour(juce::Colours::white);
                g.drawRoundedRectangle(r.expanded(1.0f), 3.0f, 2.0f);
                g.setColour(juce::Colours::white.withAlpha(0.9f));
                g.fillRect(r.getRight() - 3.0f, r.getY(), 3.0f, r.getHeight());
            }
        }
    }
    // playhead
    float px = tickToX((int)(processor_.playheadFraction() * loop_.totalTicks));
    g.setColour(juce::Colours::white.withAlpha(0.7f));
    g.drawVerticalLine((int)px, full.getY() + 2, full.getBottom() - 2);
}

void MidiEditor::mouseDown(const juce::MouseEvent& e)
{
    grabKeyboardFocus();
    int ti, ni; bool resize;
    dragChanged_ = false;
    if (hitTest(e.position, ti, ni, resize)) {
        selTrack_ = ti; selNote_ = ni;
        auto& n = loop_.tracks[(size_t)ti].notes[(size_t)ni];
        drag_ = resize ? Drag::Resize : Drag::Move;
        dragStartTick_ = xToTick(e.position.x);
        int lo, hi; pitchRange(lo, hi);
        bool drumStrip = (int)loop_.tracks[(size_t)ti].layer == 3 && layerFilter_ < 0;
        dragStartPitch_ = drumStrip ? yToPitch(e.position.y, drumArea(), 34, 48)
                                    : yToPitch(e.position.y, gridArea(), lo, hi);
        origStart_ = n.startTick; origPitch_ = n.pitch; origDur_ = n.durationTicks;
        processor_.previewNote(n.pitch, n.channel, n.velocity);
    } else {
        selTrack_ = selNote_ = -1;
        drag_ = Drag::None;
        panStartX_ = e.position.x; panStartView_ = viewStart_;
    }
    repaint();
}
void MidiEditor::mouseDrag(const juce::MouseEvent& e)
{
    if (drag_ == Drag::None) {  // arrastar vazio = pan do zoom
        if (zoom_ > 1) {
            auto a = gridArea();
            int dt = (int)std::lround((panStartX_ - e.position.x) / a.getWidth() * viewTicks());
            viewStart_ = juce::jlimit(0, juce::jmax(0, loop_.totalTicks - viewTicks()),
                                       panStartView_ + dt);
            repaint();
        }
        return;
    }
    if (!hasSelection()) return;
    auto& n = loop_.tracks[(size_t)selTrack_].notes[(size_t)selNote_];
    int dTick = xToTick(e.position.x) - dragStartTick_;
    if (drag_ == Drag::Move) {
        int newStart = juce::jlimit(0, loop_.totalTicks - kSnap,
                                    (int)std::lround((origStart_ + dTick) / (double)kSnap) * kSnap);
        int lo, hi; pitchRange(lo, hi);
        bool drumStrip = (int)loop_.tracks[(size_t)selTrack_].layer == 3 && layerFilter_ < 0;
        int curPitch = drumStrip ? yToPitch(e.position.y, drumArea(), 34, 48)
                                 : yToPitch(e.position.y, gridArea(), lo, hi);
        int newPitch = juce::jlimit(0, 127, origPitch_ + (curPitch - dragStartPitch_));
        if ((int)loop_.tracks[(size_t)selTrack_].layer == 3)
            newPitch = nearestDrumPitch(newPitch);  // bateria troca de peca
        if (!dragChanged_ && (newStart != n.startTick || newPitch != n.pitch)) pushUndo();
        if (newPitch != n.pitch) processor_.previewNote(newPitch, n.channel, n.velocity);
        if (newStart != n.startTick || newPitch != n.pitch) {
            dragChanged_ = true;
            n.startTick = newStart; n.pitch = newPitch;
            commit();  // entra no proximo loop mesmo durante o playback
        }
    } else {
        int newDur = juce::jmax(kSnap,
            (int)std::lround((origDur_ + dTick) / (double)kSnap) * kSnap);
        newDur = juce::jmin(newDur, loop_.totalTicks - n.startTick);
        if (!dragChanged_ && newDur != n.durationTicks) pushUndo();
        if (newDur != n.durationTicks) { dragChanged_ = true; n.durationTicks = newDur; commit(); }
    }
    repaint();
}
void MidiEditor::mouseUp(const juce::MouseEvent&)
{
    if (drag_ != Drag::None && dragChanged_) commit();
    drag_ = Drag::None;
    dragChanged_ = false;
}
void MidiEditor::mouseDoubleClick(const juce::MouseEvent& e)
{
    int ti, ni; bool resize;
    if (hitTest(e.position, ti, ni, resize)) return;  // duplo numa nota nao adiciona
    int layer = layerFilter_ < 0 ? 0 : layerFilter_;
    // no modo Todas, clique duplo na faixa de baixo adiciona bateria
    if (layerFilter_ < 0 && e.position.y >= drumArea().getY()) layer = 3;
    pushUndo();
    ti = ensureTrack(layer);
    Note n;
    n.startTick = juce::jlimit(0, loop_.totalTicks - kSnap,
                               (int)std::lround(xToTick(e.position.x) / (double)kSnap) * kSnap);
    if (layer == 3) {
        auto a = layerFilter_ < 0 ? drumArea() : gridArea();
        n.pitch = nearestDrumPitch(yToPitch(e.position.y, a, 34, 48));
        n.durationTicks = kSnap;
    } else {
        int lo, hi; pitchRange(lo, hi);
        n.pitch = yToPitch(e.position.y, gridArea(), lo, hi);
        n.durationTicks = kPpq;
    }
    n.velocity = 90;
    n.channel = channelForLayer(layer);
    auto& notes = loop_.tracks[(size_t)ti].notes;
    notes.push_back(n);
    selTrack_ = ti; selNote_ = (int)notes.size() - 1;
    processor_.previewNote(n.pitch, n.channel, n.velocity);
    commit();
}
bool MidiEditor::keyPressed(const juce::KeyPress& key)
{
    if (key == juce::KeyPress::deleteKey || key == juce::KeyPress::backspaceKey) {
        deleteSelected();
        return true;
    }
    if (key.getModifiers().isCommandDown() && key.getKeyCode() == 'Z') {
        undo();
        return true;
    }
    return false;
}
