#pragma once
#include "PluginProcessor.h"
#include "LookAndFeel.h"

class PianoRoll : public juce::Component
{
public:
    explicit PianoRoll(BackgroundJDProcessor& p) : processor_(p) {}
    void paint(juce::Graphics&) override;
    void mouseDrag(const juce::MouseEvent&) override;
    void mouseUp(const juce::MouseEvent&) override { dragging_ = false; }
private:
    BackgroundJDProcessor& processor_;
    bool dragging_ = false;
};

class BackgroundJDEditor : public juce::AudioProcessorEditor,
                           public juce::DragAndDropContainer,
                           private juce::Timer
{
public:
    explicit BackgroundJDEditor(BackgroundJDProcessor& p);
    ~BackgroundJDEditor() override = default;
    void paint(juce::Graphics&) override;
    void resized() override;
    void timerCallback() override { pianoRoll_.repaint(); }

private:
    BackgroundJDProcessor& processor_;
    BackgroundJDLookAndFeel lookAndFeel_;

    juce::Label titleLabel_, seedLabel_, statusLabel_;
    juce::TextButton playButton_{juce::String::fromUTF8("\xe2\x96\xb6 Preview")};
    PianoRoll pianoRoll_{processor_};
    juce::TextButton generateButton_{"GERAR NOVO"};
    juce::TextButton applyButton_{"Aplicar na mesma seed"};
    juce::ToggleButton lockSeedButton_{"Travar seed"};
    juce::TextButton exportMidiButton_{"Exportar MIDI"};
    juce::ToggleButton fxButton_{"FX"};
    juce::ToggleButton hyperButton_{"HYPER"};

    struct Control {
        juce::Label label;
        std::unique_ptr<juce::ComboBox> combo;
        std::unique_ptr<juce::Slider> slider;
        std::unique_ptr<juce::AudioProcessorValueTreeState::ComboBoxAttachment> comboAtt;
        std::unique_ptr<juce::AudioProcessorValueTreeState::SliderAttachment> sliderAtt;
    };
    std::vector<std::unique_ptr<Control>> controls_;

    struct Toggle {
        juce::ToggleButton button;
        std::unique_ptr<juce::AudioProcessorValueTreeState::ButtonAttachment> att;
    };
    std::vector<std::unique_ptr<Toggle>> toggles_;

    void addCombo(const char* id, const juce::String& name);
    void addSlider(const char* id, const juce::String& name);
    void addToggle(const char* id, const juce::String& name);
    void refreshSeed();

    JUCE_DECLARE_NON_COPYABLE_WITH_LEAK_DETECTOR(BackgroundJDEditor)
};
