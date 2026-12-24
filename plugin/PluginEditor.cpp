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

    addCombo("mode", "Modo");
    addCombo("drums", "Bateria");
    addCombo("bass", "Baixo");
    addCombo("chords", "Acordes");
    addCombo("melody", "Melodia");
    addCombo("root", "Tom");
    addCombo("scale", "Escala");
    addCombo("meter", "Compasso");
    addCombo("bassOctave", "Oitava baixo");
    addCombo("chordOctave", "Oitava acordes");
    addCombo("melodyOctave", "Oitava melodia");
    addSlider("complexity", "Complexidade");
    addSlider("bassBoost", "Bass boost");
    addSlider("humanize", juce::String::fromUTF8("Humaniza\xc3\xa7\xc3\xa3o"));

    addToggle("layerMelody", "Melodia");
    addToggle("layerChords", "Acordes");
    addToggle("layerBass", "Baixo");
    addToggle("layerDrums", "Bateria");
    addToggle("preview", "Preview sonoro");

    fxButton_.onClick = [this] { processor_.setFx(fxButton_.getToggleState()); };
    hyperButton_.onClick = [this] { processor_.setHyper(hyperButton_.getToggleState()); };
    addAndMakeVisible(fxButton_);
    addAndMakeVisible(hyperButton_);

    refreshSeed();

    // setSize por ultimo: garante resized() com todos os controles ja criados
    setSize(980, 680);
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
    juce::ColourGradient grad(juce::Colour(0xff0b0d12), 0, 0,
                              juce::Colour(0xff10141f), 0, bounds.getHeight(), false);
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

    auto buttons = area.removeFromTop(38);
    generateButton_.setBounds(buttons.removeFromLeft(170).reduced(3));
    applyButton_.setBounds(buttons.removeFromLeft(190).reduced(3));
    lockSeedButton_.setBounds(buttons.removeFromLeft(120).reduced(3));
    exportMidiButton_.setBounds(buttons.removeFromLeft(140).reduced(3));
    fxButton_.setBounds(buttons.removeFromLeft(80).reduced(3));
    hyperButton_.setBounds(buttons.removeFromLeft(100).reduced(3));

    auto toggles = area.removeFromTop(30);
    for (auto& t : toggles_)
        t->button.setBounds(toggles.removeFromLeft(150).reduced(3));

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

    statusLabel_.setBounds(area.removeFromTop(20));
    (void) area;  // piano roll entra aqui
}
