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
    generateButton_.onClick = [this] { processor_.generateNew(); refreshSeed(); };
    applyButton_.onClick = [this] { processor_.regenerateSameSeed(); refreshSeed(); };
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
    exportWavButton_.onClick = [this] {
        auto chooser = std::make_shared<juce::FileChooser>(
            "Exportar WAV", juce::File::getSpecialLocation(juce::File::userDocumentsDirectory),
            "*.wav");
        chooser->launchAsync(juce::FileBrowserComponent::saveMode,
            [this, chooser](const juce::FileChooser& fc) {
                auto file = fc.getResult();
                if (file != juce::File())
                    statusLabel_.setText(processor_.exportWavToFile(file.withFileExtension("wav")),
                                         juce::dontSendNotification);
            });
    };
    addAndMakeVisible(exportWavButton_);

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
    addToggle("preview", "Preview sonoro");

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

    refreshSeed();

    // setSize por ultimo: garante resized() com todos os controles ja criados
    setSize(980, 860);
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
                       + "  (cada clique em GERAR NOVO sorteia outra)",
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
    exportWavButton_.setBounds(exports.reduced(3));
    statusLabel_.setBounds(area.removeFromTop(20));
    pianoRoll_.setBounds(area.reduced(0, 4));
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
                                           juce::Colour(0xfff59e0b), juce::Colour(0xff64748b) };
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
