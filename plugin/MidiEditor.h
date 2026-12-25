#pragma once
#include "PluginProcessor.h"
#include "LookAndFeel.h"

// Editor de MIDI (aba "Editar MIDI"): piano roll editavel, identico ao
// MidiEditorView do Android. Arrastar move (tempo+pitch, snap semicolcheia/
// semitom), borda direita altera duracao, clique duplo adiciona nota na
// camada selecionada, Apagar remove a selecionada, Desfazer volta (pilha).
class MidiEditor : public juce::Component
{
public:
    explicit MidiEditor(BackgroundJDProcessor& p) : processor_(p)
    {
        setWantsKeyboardFocus(true);
        reload();
    }

    // Recarrega do loop atual (ex.: apos GERAR NOVO). Nao mexe no undo.
    void reload(bool clearUndo = false)
    {
        if (clearUndo) undoStack_.clear();
        loop_ = processor_.currentLoop();
        selTrack_ = selNote_ = -1;
        computeRange();  // faixa fixa ate recarregar: arrastar nao pula
        repaint();
    }
    void setLayerFilter(int layer)
    { layerFilter_ = layer; selTrack_ = selNote_ = -1; computeRange(); repaint(); }
    void setZoom(int z)  // 1, 2 ou 4x horizontal
    {
        zoom_ = juce::jlimit(1, 4, z);
        viewStart_ = juce::jlimit(0, juce::jmax(0, loop_.totalTicks - viewTicks()), viewStart_);
        repaint();
    }
    int zoom() const { return zoom_; }
    int layerFilter() const { return layerFilter_; }
    bool hasSelection() const { return selTrack_ >= 0 && selNote_ >= 0; }
    bool canUndo() const { return !undoStack_.empty(); }
    std::function<void()> onEdited;  // avisa a interface (indicador "editado")

    void deleteSelected()
    {
        if (!hasSelection()) return;
        pushUndo();
        auto& notes = loop_.tracks[(size_t)selTrack_].notes;
        if (selNote_ < (int)notes.size()) notes.erase(notes.begin() + selNote_);
        selTrack_ = selNote_ = -1;
        commit();
    }
    void undo()
    {
        if (undoStack_.empty()) return;
        loop_ = undoStack_.back();
        undoStack_.pop_back();
        selTrack_ = selNote_ = -1;
        commit();
    }

    void paint(juce::Graphics& g) override;
    void mouseDown(const juce::MouseEvent&) override;
    void mouseDrag(const juce::MouseEvent&) override;
    void mouseUp(const juce::MouseEvent&) override;
    void mouseDoubleClick(const juce::MouseEvent&) override;
    bool keyPressed(const juce::KeyPress&) override;

private:
    static constexpr int kSnap = 120;  // semicolcheia (PPQ 480)
    BackgroundJDProcessor& processor_;
    backgroundjd::Loop loop_;
    std::vector<backgroundjd::Loop> undoStack_;
    int layerFilter_ = -1;  // -1 Todas, 0..3 camada
    int rangeLo_ = 36, rangeHi_ = 72;  // faixa de pitch estavel
    int zoom_ = 1, viewStart_ = 0;
    int viewTicks() const { return juce::jmax(480, loop_.totalTicks / zoom_); }
    void computeRange();
    int selTrack_ = -1, selNote_ = -1;
    enum class Drag { None, Move, Resize } drag_ = Drag::None;
    int dragStartTick_ = 0, dragStartPitch_ = 0, origStart_ = 0, origPitch_ = 0, origDur_ = 0;
    bool dragChanged_ = false;
    float panStartX_ = 0; int panStartView_ = 0;

    void pushUndo()
    {
        undoStack_.push_back(loop_);
        if (undoStack_.size() > 50) undoStack_.erase(undoStack_.begin());
    }
    void commit()
    {
        processor_.applyEditedLoop(loop_);
        if (onEdited) onEdited();
        repaint();
    }
    // Geometria (mesmas regras do Android)
    juce::Rectangle<float> gridArea() const;
    juce::Rectangle<float> drumArea() const;  // faixa da bateria no modo Todas
    void pitchRange(int& lo, int& hi) const;
    float tickToX(int tick) const;
    int xToTick(float x) const;
    float pitchToY(int pitch, juce::Rectangle<float> area, int lo, int hi) const;
    int yToPitch(float y, juce::Rectangle<float> area, int lo, int hi) const;
    juce::Rectangle<float> noteRect(int trackIdx, const backgroundjd::Note& n) const;
    bool hitTest(juce::Point<float> pos, int& trackIdx, int& noteIdx, bool& onResizeEdge) const;
    bool editable(int trackIdx) const
    {
        return layerFilter_ < 0 || (int)loop_.tracks[(size_t)trackIdx].layer == layerFilter_;
    }
    int ensureTrack(int layer);
    static int channelForLayer(int layer) { return layer == 3 ? 9 : layer; }
    static int nearestDrumPitch(int pitch)
    {
        static const int pieces[4] = {36, 38, 42, 46};
        int best = pieces[0];
        for (int p : pieces) if (std::abs(p - pitch) < std::abs(best - pitch)) best = p;
        return best;
    }
    JUCE_DECLARE_NON_COPYABLE_WITH_LEAK_DETECTOR(MidiEditor)
};
