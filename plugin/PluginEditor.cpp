#include "PluginEditor.h"

BackgroundJDEditor::BackgroundJDEditor(BackgroundJDProcessor& p)
    : AudioProcessorEditor(&p), processor_(p)
{
    setLookAndFeel(&lookAndFeel_);
    setResizable(true, true);

    titleLabel_.setText("Background JD", juce::dontSendNotification);
    titleLabel_.setFont(juce::FontOptions().withHeight(30.0f).withStyle("Bold"));
    addAndMakeVisible(titleLabel_);

    seedLabel_.setFont(juce::FontOptions().withHeight(12.0f));
    addAndMakeVisible(seedLabel_);
    statusLabel_.setFont(juce::FontOptions().withHeight(12.0f));
    addAndMakeVisible(statusLabel_);

    playButton_.setName("primary");
    playButton_.onClick = [this] {
        bool on = !processor_.internalPlaying();
        processor_.setInternalPlaying(on);
        playButton_.setButtonText(on ? juce::String::fromUTF8("\xe2\x8f\xb8 Parar")
                                     : juce::String::fromUTF8("\xe2\x96\xb6 Preview"));
    };
    addAndMakeVisible(playButton_);
    addAndMakeVisible(pianoRoll_);
    startTimerHz(30);

    generateButton_.setName("primary");
    generateButton_.onClick = [this] { processor_.generateNew(); midiEditor_.reload(true); refreshSeed(); };
    applyButton_.onClick = [this] { processor_.regenerateSameSeed(); midiEditor_.reload(true); refreshSeed(); };
    lockSeedButton_.onClick = [this] { processor_.setSeedLocked(lockSeedButton_.getToggleState()); };
    addAndMakeVisible(generateButton_);
    addAndMakeVisible(applyButton_);
    addAndMakeVisible(lockSeedButton_);

    exportMidiButton_.onClick = [this] {
        auto chooser = std::make_shared<juce::FileChooser>(
            "Exportar MIDI", juce::File::getSpecialLocation(juce::File::userDocumentsDirectory),
            "*.mid");
        chooser->launchAsync(juce::FileBrowserComponent::saveMode,
            [this, chooser](const juce::FileChooser& fc) {
                auto file = fc.getResult();
                if (file != juce::File())
                    statusLabel_.setText(processor_.exportMidiToFile(file.withFileExtension("mid")),
                                         juce::dontSendNotification);
            });
    };
    addAndMakeVisible(exportMidiButton_);
    exportMp3Button_.onClick = [this] {
        auto chooser = std::make_shared<juce::FileChooser>(
            "Exportar MP3", juce::File::getSpecialLocation(juce::File::userDocumentsDirectory),
            "*.mp3");
        chooser->launchAsync(juce::FileBrowserComponent::saveMode,
            [this, chooser](const juce::FileChooser& fc) {
                auto file = fc.getResult();
                if (file != juce::File())
                    statusLabel_.setText(processor_.exportMp3ToFile(file.withFileExtension("mp3")),
                                         juce::dontSendNotification);
            });
    };
    addAndMakeVisible(exportMp3Button_);

    addCombo("mode", "Modo");
    addCombo("drums", "Bateria");
    addCombo("bass", "Baixo");
    addCombo("chords", "Acordes");
    addCombo("melody", "Melodia");
    addCombo("root", "Tom");
    addCombo("scale", "Escala");
    addCombo("meter", "Compasso");
    addSlider("bassOctave", "OIT. BAIXO");
    addSlider("chordOctave", "OIT. ACORDES");
    addSlider("melodyOctave", "OIT. MELODIA");
    addSlider("bpm", "BPM");
    addSlider("complexity", "Complexidade");
    addSlider("bassBoost", "Bass boost");
    addSlider("humanize", juce::String::fromUTF8("Humaniza\xc3\xa7\xc3\xa3o"));

    addToggle("layerMelody", "Melodia");
    addToggle("layerChords", "Acordes");
    addToggle("layerBass", "Baixo");
    addToggle("layerDrums", "Bateria");

    fxButton_.onClick = [this] {
        bool on = fxButton_.getToggleState();
        processor_.setFx(on);
        hyperSwitch_.setEnabled(on);
        hyperSwitch_.setAlpha(on ? 1.0f : 0.35f);
        if (!on && hyperSwitch_.on) {
            hyperSwitch_.on = false;
            processor_.setHyper(false);
            hyperSwitch_.repaint();
        }
    };
    hyperSwitch_.setEnabled(false);
    hyperSwitch_.setAlpha(0.35f);
    hyperSwitch_.onChange = [this] (bool on) { processor_.setHyper(on); };
    addAndMakeVisible(fxButton_);
    addAndMakeVisible(hyperSwitch_);

    presetLabel_.setText("Preset", juce::dontSendNotification);
    addAndMakeVisible(presetLabel_);
    if (auto* param = dynamic_cast<juce::AudioParameterChoice*>(processor_.apvts.getParameter("preset")))
        presetCombo_.addItemList(param->choices, 1);
    presetAtt_ = std::make_unique<juce::AudioProcessorValueTreeState::ComboBoxAttachment>(
        processor_.apvts, "preset", presetCombo_);
    presetCombo_.onChange = [this] { applyPreset(presetCombo_.getSelectedItemIndex()); };
    addAndMakeVisible(presetCombo_);
    variationLabel_.setText(juce::String::fromUTF8("Varia\xc3\xa7\xc3\xa3o"), juce::dontSendNotification);
    addAndMakeVisible(variationLabel_);
    const char* varNames[4] = {"A", "B", "C", "D"};
    for (int i = 0; i < 4; ++i) {
        variationButtons_[i].setButtonText(varNames[i]);
        variationButtons_[i].onClick = [this, i] { processor_.setVariation(i); midiEditor_.reload(true); refreshVariation(); refreshSeed(); };
        addAndMakeVisible(variationButtons_[i]);
    }
    midiLayerLabel_.setText("MIDI por camada", juce::dontSendNotification);
    addAndMakeVisible(midiLayerLabel_);
    stemLabel_.setText("Stems MP3", juce::dontSendNotification);
    addAndMakeVisible(stemLabel_);
    const char* layerNames[4] = {"Melodia", "Acordes", "Baixo", "Bateria"};
    for (int i = 0; i < 4; ++i) {
        midiLayerButtons_[i].setButtonText(layerNames[i]);
        midiLayerButtons_[i].onClick = [this, i] { exportLayer(true, i); };
        addAndMakeVisible(midiLayerButtons_[i]);
        stemButtons_[i].setButtonText(layerNames[i]);
        stemButtons_[i].onClick = [this, i] { exportLayer(false, i); };
        addAndMakeVisible(stemButtons_[i]);
    }
    // estado restaurado (FX/HYPER/variação salvos no projeto)
    if (processor_.fxOn()) {
        fxButton_.setToggleState(true, juce::dontSendNotification);
        processor_.setFx(true);
        hyperSwitch_.setEnabled(true);
        hyperSwitch_.setAlpha(1.0f);
        hyperSwitch_.on = processor_.hyperOn();
        hyperSwitch_.repaint();
    }
    // --- Aba Editar MIDI ---
    tabBar_.onChange = [this] (int i) { setTab(i); };
    addAndMakeVisible(tabBar_);
    const char* editorLayers[5] = {"Todas", "Melodia", "Acordes", "Baixo", "Bateria"};
    for (int i = 0; i < 5; ++i) {
        editorLayerButtons_[i].setButtonText(editorLayers[i]);
        editorLayerButtons_[i].onClick = [this, i] {
            midiEditor_.setLayerFilter(i - 1);
            refreshTabs();
        };
        addAndMakeVisible(editorLayerButtons_[i]);
    }
    editorGenerateButton_.setName("primary");
    editorGenerateButton_.onClick = [this] {
        processor_.generateNew(); midiEditor_.reload(true); refreshSeed();
    };
    addAndMakeVisible(editorGenerateButton_);
    zoomOutButton_.onClick = [this] { midiEditor_.setZoom(midiEditor_.zoom() / 2); };
    zoomInButton_.onClick = [this] { midiEditor_.setZoom(midiEditor_.zoom() * 2); };
    addAndMakeVisible(zoomOutButton_); addAndMakeVisible(zoomInButton_);
    deleteNoteButton_.onClick = [this] { midiEditor_.deleteSelected(); refreshSeed(); };
    undoButton_.onClick = [this] { midiEditor_.undo(); refreshSeed(); };
    addAndMakeVisible(deleteNoteButton_);
    addAndMakeVisible(undoButton_);
    editorHintLabel_.setText(juce::String::fromUTF8(
        "Arraste a nota pra mover (tempo e altura) \xc2\xb7 borda direita muda a dura\xc3\xa7\xc3\xa3o "
        "\xc2\xb7 clique duplo adiciona nota \xc2\xb7 Delete apaga a selecionada"),
        juce::dontSendNotification);
    editorHintLabel_.setFont(juce::FontOptions().withHeight(12.0f));
    addAndMakeVisible(editorHintLabel_);
    midiEditor_.onEdited = [this] { refreshSeed(); };
    addAndMakeVisible(midiEditor_);

    refreshVariation();
    refreshSeed();
    setTab(0);

    // setSize por ultimo: garante resized() com todos os controles ja criados
    setSize(980, 980);
    resized();
}

void BackgroundJDEditor::addCombo(const char* id, const juce::String& name)
{
    auto c = std::make_unique<Control>();
    c->label.setText(name, juce::dontSendNotification);
    addAndMakeVisible(c->label);
    c->combo = std::make_unique<juce::ComboBox>();
    if (auto* param = dynamic_cast<juce::AudioParameterChoice*>(processor_.apvts.getParameter(id)))
        c->combo->addItemList(param->choices, 1);
    addAndMakeVisible(*c->combo);
    c->comboAtt = std::make_unique<juce::AudioProcessorValueTreeState::ComboBoxAttachment>(
        processor_.apvts, id, *c->combo);
    controls_.push_back(std::move(c));
}

void BackgroundJDEditor::addSlider(const char* id, const juce::String& name)
{
    auto c = std::make_unique<Control>();
    c->label.setText(name, juce::dontSendNotification);
    addAndMakeVisible(c->label);
    c->slider = std::make_unique<juce::Slider>(juce::Slider::RotaryHorizontalVerticalDrag,
                                               juce::Slider::TextBoxBelow);
    addAndMakeVisible(*c->slider);
    c->sliderAtt = std::make_unique<juce::AudioProcessorValueTreeState::SliderAttachment>(
        processor_.apvts, id, *c->slider);
    controls_.push_back(std::move(c));
}

void BackgroundJDEditor::addToggle(const char* id, const juce::String& name)
{
    auto t = std::make_unique<Toggle>();
    t->button.setButtonText(name);
    addAndMakeVisible(t->button);
    t->att = std::make_unique<juce::AudioProcessorValueTreeState::ButtonAttachment>(
        processor_.apvts, id, t->button);
    toggles_.push_back(std::move(t));
}

void BackgroundJDEditor::refreshSeed()
{
    seedLabel_.setText("Seed: " + juce::String((juce::int64)processor_.seed())
                       + (processor_.isEdited()
                              ? juce::String::fromUTF8("  \xe2\x80\xa2 editado (GERAR NOVO volta ao gerado)")
                              : "  (cada clique em GERAR NOVO sorteia outra)"),
                       juce::dontSendNotification);
}

void BackgroundJDEditor::paint(juce::Graphics& g)
{
    auto bounds = getLocalBounds().toFloat();
    juce::ColourGradient grad(juce::Colour(0xff0b1020), 0, 0,
                              juce::Colour(0xff241543), bounds.getWidth(),
                              bounds.getHeight(), false);
    grad.addColour(0.45, juce::Colour(0xff16203a));
    g.setGradientFill(grad);
    g.fillAll();
    // brilho de acento no topo
    juce::ColourGradient glow(bjd::accent.withAlpha(0.20f), bounds.getCentreX(), 0,
                              juce::Colours::transparentBlack, bounds.getCentreX(), 220.0f, true);
    g.setGradientFill(glow);
    g.fillRect(bounds.removeFromTop(220.0f));
}

void BackgroundJDEditor::resized()
{
    auto area = getLocalBounds().reduced(14);
    titleLabel_.setBounds(area.removeFromTop(34));
    seedLabel_.setBounds(area.removeFromTop(18));
    tabBar_.setBounds(area.removeFromTop(46));
    if (tab_ == 1) {
        auto layerRow = area.removeFromTop(48);
        const int lw = layerRow.getWidth() / 5;
        for (auto& b : editorLayerButtons_) b.setBounds(layerRow.removeFromLeft(lw).reduced(3));
        auto actionRow = area.removeFromTop(48);
        int aw = actionRow.getWidth() / 6;
        editorGenerateButton_.setBounds(actionRow.removeFromLeft(aw).reduced(3));
        playButton_.setBounds(actionRow.removeFromLeft(aw).reduced(3));
        deleteNoteButton_.setBounds(actionRow.removeFromLeft(aw).reduced(3));
        undoButton_.setBounds(actionRow.removeFromLeft(aw).reduced(3));
        zoomOutButton_.setBounds(actionRow.removeFromLeft(aw).reduced(3));
        zoomInButton_.setBounds(actionRow.reduced(3));
        editorHintLabel_.setBounds(area.removeFromTop(20));
        midiEditor_.setBounds(area.reduced(0, 4));
        return;
    }

    auto buttons = area.removeFromTop(52);
    generateButton_.setBounds(buttons.removeFromLeft(buttons.getWidth() / 2).reduced(3));
    playButton_.setBounds(buttons.reduced(3));
    auto row2 = area.removeFromTop(44);
    applyButton_.setBounds(row2.removeFromLeft(row2.getWidth() * 2 / 3).reduced(3));
    lockSeedButton_.setBounds(row2.reduced(3));
    auto toggles = area.removeFromTop(64);
    for (auto& t : toggles_)
        t->button.setBounds(toggles.removeFromLeft(140).reduced(3));
    fxButton_.setBounds(toggles.removeFromLeft(70).reduced(3));
    hyperSwitch_.setBounds(toggles.removeFromLeft(110).reduced(3));

    auto presetRow = area.removeFromTop(48);
    presetLabel_.setBounds(presetRow.removeFromLeft(56).reduced(3));
    presetCombo_.setBounds(presetRow.removeFromLeft(300).reduced(3));
    variationLabel_.setBounds(presetRow.removeFromLeft(76).reduced(3));
    for (auto& b : variationButtons_)
        b.setBounds(presetRow.removeFromLeft(64).reduced(3));

    // combos em grade compacta
    std::vector<Control*> combos, knobs;
    for (auto& c : controls_)
        (c->combo ? combos : knobs).push_back(c.get());
    const int cols = 3;
    const int rows = (int)((combos.size() + cols - 1) / cols);
    auto grid = area.removeFromTop(rows * 56);
    const int cellW = grid.getWidth() / cols;
    for (size_t i = 0; i < combos.size(); ++i) {
        int col = (int)i % cols, row = (int)i / cols;
        juce::Rectangle<int> cell(grid.getX() + col * cellW, grid.getY() + row * 56, cellW, 56);
        cell.reduce(6, 3);
        combos[i]->label.setBounds(cell.removeFromTop(16));
        combos[i]->combo->setBounds(cell.removeFromTop(30));
    }

    // knobs grandes numa fileira propria
    auto knobRow = area.removeFromTop(130);
    const int knobW = knobRow.getWidth() / juce::jmax(1, (int)knobs.size());
    for (size_t i = 0; i < knobs.size(); ++i) {
        juce::Rectangle<int> cell(knobRow.getX() + (int)i * knobW, knobRow.getY(), knobW, 130);
        cell.reduce(6, 3);
        knobs[i]->label.setBounds(cell.removeFromTop(16));
        knobs[i]->label.setJustificationType(juce::Justification::centred);
        knobs[i]->slider->setBounds(cell);
    }

    auto exports = area.removeFromTop(48);
    exportMidiButton_.setBounds(exports.removeFromLeft(exports.getWidth() / 2).reduced(3));
    exportMp3Button_.setBounds(exports.reduced(3));
    auto midiRow = area.removeFromTop(44);
    midiLayerLabel_.setBounds(midiRow.removeFromLeft(120).reduced(3));
    { const int w = midiRow.getWidth() / 4;
      for (auto& b : midiLayerButtons_) b.setBounds(midiRow.removeFromLeft(w).reduced(3)); }
    auto stemRow = area.removeFromTop(44);
    stemLabel_.setBounds(stemRow.removeFromLeft(120).reduced(3));
    { const int w = stemRow.getWidth() / 4;
      for (auto& b : stemButtons_) b.setBounds(stemRow.removeFromLeft(w).reduced(3)); }
    statusLabel_.setBounds(area.removeFromTop(20));
    pianoRoll_.setBounds(area.reduced(0, 4));
}


void BackgroundJDEditor::refreshVariation()
{
    for (int i = 0; i < 4; ++i)
        variationButtons_[i].setName(i == processor_.variation() ? "primary" : "");
    repaint();
}

void BackgroundJDEditor::exportLayer(bool midi, int layer)
{
    static const char* names[4] = {"melodia", "acordes", "baixo", "bateria"};
    auto chooser = std::make_shared<juce::FileChooser>(
        midi ? "Exportar MIDI da camada" : "Exportar stem MP3",
        juce::File::getSpecialLocation(juce::File::userDocumentsDirectory)
            .getChildFile(juce::String("background-jd-") + names[layer] + (midi ? ".mid" : ".mp3")),
        midi ? "*.mid" : "*.mp3");
    chooser->launchAsync(juce::FileBrowserComponent::saveMode,
        [this, chooser, midi, layer](const juce::FileChooser& fc) {
            auto file = fc.getResult();
            if (file != juce::File())
                statusLabel_.setText(midi ? processor_.exportMidiToFile(file.withFileExtension("mid"), layer)
                                          : processor_.exportMp3ToFile(file.withFileExtension("mp3"), layer),
                                     juce::dontSendNotification);
        });
}

void BackgroundJDEditor::applyPreset(int idx)
{
    if (idx <= 0) return;
    // modo, bateria, baixo, acordes, melodia, complexidade, bpm, humanizacao, bassBoost, fx, hyper
    struct P { int mode, drums, bass, chords, melody; float cx, bpm, hum, boost; bool fx, hyper; };
    static const P presets[5] = {
        {},
        {0, 0, 0, 1, 0, 0.25f, 145.0f, 0.15f, 1.0f, true, false},   // Trap melancolico
        {0, 2, 2, 0, 0, 0.55f, 160.0f, 0.10f, 0.7f, true, false},   // Math rock limpo
        {1, 2, 2, 2, 1, 0.70f, 165.0f, 0.08f, 0.9f, true, true},    // Hyper pesado
        {0, 1, 1, 1, 0, 0.15f, 110.0f, 0.35f, 0.6f, true, false},   // Lo-fi espacado
    };
    const P& pr = presets[juce::jlimit(0, 4, idx)];
    auto setChoice = [this](const char* id, int v) {
        if (auto* param = dynamic_cast<juce::AudioParameterChoice*>(processor_.apvts.getParameter(id)))
            param->setValueNotifyingHost(param->convertTo0to1((float)v));
    };
    auto setFloat = [this](const char* id, float v) {
        if (auto* param = processor_.apvts.getParameter(id))
            param->setValueNotifyingHost(param->convertTo0to1(v));
    };
    setChoice("mode", pr.mode); setChoice("drums", pr.drums); setChoice("bass", pr.bass);
    setChoice("chords", pr.chords); setChoice("melody", pr.melody);
    setFloat("complexity", pr.cx); setFloat("bpm", pr.bpm);
    setFloat("humanize", pr.hum); setFloat("bassBoost", pr.boost);
    fxButton_.setToggleState(pr.fx, juce::sendNotification);
    hyperSwitch_.on = pr.fx && pr.hyper;
    processor_.setHyper(hyperSwitch_.on);
    hyperSwitch_.repaint();
    processor_.regenerateSameSeed();
    midiEditor_.reload(true);
    refreshSeed();
}


void PianoRoll::paint(juce::Graphics& g)
{
    auto bounds = getLocalBounds().toFloat();
    g.setColour(bjd::panel);
    g.fillRoundedRectangle(bounds, 10.0f);
    g.setColour(bjd::panelEdge);
    g.drawRoundedRectangle(bounds.reduced(0.5f), 10.0f, 1.0f);

    auto loop = processor_.currentLoop();
    if (loop.totalTicks <= 0) return;
    int minPitch = 127, maxPitch = 0;
    for (auto& track : loop.tracks)
        for (auto& n : track.notes)
            if (n.channel != 9) {
                minPitch = juce::jmin(minPitch, n.pitch);
                maxPitch = juce::jmax(maxPitch, n.pitch);
            }
    if (maxPitch <= minPitch) { minPitch = 36; maxPitch = 72; }
    minPitch -= 2; maxPitch += 2;

    const juce::Colour layerColours[4] = { bjd::accent2, bjd::accent,
                                           juce::Colour(0xff34d399), juce::Colour(0xfff59e0b) };
    // linhas de compasso
    const int barTicks = loop.totalTicks / juce::jmax(1, loop.params.bars);
    g.setColour(bjd::panelEdge.withAlpha(0.6f));
    for (int b = 1; b < loop.params.bars; ++b) {
        float x = bounds.getX() + bounds.getWidth() * (float)(b * barTicks) / (float)loop.totalTicks;
        g.drawVerticalLine((int)x, bounds.getY() + 4, bounds.getBottom() - 4);
    }
    for (auto& track : loop.tracks) {
        g.setColour(layerColours[(int)track.layer]);
        for (auto& n : track.notes) {
            float x = bounds.getX() + bounds.getWidth() * (float)n.startTick / (float)loop.totalTicks;
            float w = juce::jmax(3.0f, bounds.getWidth() * (float)n.durationTicks / (float)loop.totalTicks);
            float y;
            if (n.channel == 9)
                y = bounds.getBottom() - 8.0f - (float)((n.pitch % 12) * 2);
            else
                y = bounds.getY() + 6.0f + (bounds.getHeight() - 14.0f)
                    * (float)(maxPitch - n.pitch) / (float)(maxPitch - minPitch);
            g.fillRoundedRectangle(x, y - 2.5f, w, 5.0f, 2.0f);
        }
    }
    // playhead
    float px = bounds.getX() + bounds.getWidth() * (float)processor_.playheadFraction();
    g.setColour(juce::Colours::white.withAlpha(0.85f));
    g.drawVerticalLine((int)px, bounds.getY() + 2, bounds.getBottom() - 2);
    g.setColour(bjd::muted);
    g.setFont(juce::FontOptions().withHeight(11.0f));
    g.drawText(juce::String::fromUTF8("arraste daqui pra DAW pra soltar o MIDI"),
               getLocalBounds().reduced(8, 4), juce::Justification::bottomRight);
}

void PianoRoll::mouseDrag(const juce::MouseEvent& e)
{
    if (dragging_ || e.getDistanceFromDragStart() < 8) return;
    dragging_ = true;
    auto file = processor_.writeTempMidiFile();
    juce::DragAndDropContainer::performExternalDragDropOfFiles(
        { file.getFullPathName() }, false, this);
}

void BackgroundJDEditor::setTab(int tab)
{
    tab_ = tab;
    bool gen = tab == 0;
    generateButton_.setVisible(gen);
    applyButton_.setVisible(gen);
    lockSeedButton_.setVisible(gen);
    exportMidiButton_.setVisible(gen);
    exportMp3Button_.setVisible(gen);
    presetLabel_.setVisible(gen);
    presetCombo_.setVisible(gen);
    variationLabel_.setVisible(gen);
    midiLayerLabel_.setVisible(gen);
    stemLabel_.setVisible(gen);
    statusLabel_.setVisible(gen);
    pianoRoll_.setVisible(gen);
    fxButton_.setVisible(gen);
    hyperSwitch_.setVisible(gen);
    for (auto& b : variationButtons_) b.setVisible(gen);
    for (auto& b : midiLayerButtons_) b.setVisible(gen);
    for (auto& b : stemButtons_) b.setVisible(gen);
    for (auto& t : toggles_) t->button.setVisible(gen);
    for (auto& c : controls_) {
        c->label.setVisible(gen);
        if (c->combo) c->combo->setVisible(gen);
        if (c->slider) c->slider->setVisible(gen);
    }
    midiEditor_.setVisible(!gen);
    editorGenerateButton_.setVisible(!gen);
    zoomOutButton_.setVisible(!gen); zoomInButton_.setVisible(!gen);
    deleteNoteButton_.setVisible(!gen);
    undoButton_.setVisible(!gen);
    editorHintLabel_.setVisible(!gen);
    for (auto& b : editorLayerButtons_) b.setVisible(!gen);
    if (!gen) midiEditor_.reload();
    refreshTabs();
    resized();
    repaint();
}

void BackgroundJDEditor::refreshTabs()
{
    tabBar_.setSelected(tab_);
    for (int i = 0; i < 5; ++i)
        editorLayerButtons_[i].setName(i - 1 == midiEditor_.layerFilter() ? "primary" : "");
    repaint();
}
