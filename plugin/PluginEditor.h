#pragma once
#include "PluginProcessor.h"
#include "LookAndFeel.h"
#include "MidiEditor.h"
#include "TabBar.h"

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
    void timerCallback() override
    {
        pianoRoll_.repaint();
        if (tab_ == 1) midiEditor_.repaint();
        bool on = processor_.internalPlaying();
        playButton_.setButtonText(on ? juce::String::fromUTF8("\xe2\x8f\xb8 Parar")
                                     : juce::String::fromUTF8("\xe2\x96\xb6 Preview"));
    }

private:
    BackgroundJDProcessor& processor_;
    BackgroundJDLookAndFeel lookAndFeel_;

    juce::Label titleLabel_, seedLabel_, statusLabel_;
    juce::TextButton playButton_{juce::String::fromUTF8("\xe2\x96\xb6 Preview")};
    PianoRoll pianoRoll_{processor_};
    juce::TextButton generateButton_{"GERAR NOVO"};
    juce::TextButton applyButton_{"Aplicar na mesma seed"};
    juce::ToggleButton lockSeedButton_{"Travar seed"};
    juce::TextButton exportMidiButton_{"Compartilhar MIDI"};
    juce::TextButton exportMp3Button_{"Compartilhar MP3"};
    juce::Label presetLabel_, variationLabel_, midiLayerLabel_, stemLabel_;
    // Abas Gerar | Editar MIDI (identico ao Android)
    int tab_ = 0;
    TabBar tabBar_;
    MidiEditor midiEditor_{processor_};
    juce::TextButton editorLayerButtons_[5];  // Todas + 4 camadas
    juce::TextButton deleteNoteButton_{"Apagar nota"};
    juce::TextButton undoButton_{"Desfazer"};
    juce::TextButton editorGenerateButton_{"GERAR NOVO"};
    juce::TextButton zoomOutButton_{"Zoom -"}, zoomInButton_{"Zoom +"};
    juce::Label editorHintLabel_;
    void setTab(int tab);
    void refreshTabs();
    juce::ComboBox presetCombo_;
    std::unique_ptr<juce::AudioProcessorValueTreeState::ComboBoxAttachment> presetAtt_;
    juce::TextButton variationButtons_[4];
    juce::TextButton midiLayerButtons_[4];
    juce::TextButton stemButtons_[4];
    void applyPreset(int idx);
    void refreshVariation();
    void exportLayer(bool midi, int layer);
    juce::ToggleButton fxButton_{"FX"};
    struct BladeSwitch : juce::Component {
        bool on = false;
        std::function<void(bool)> onChange;
        void paint(juce::Graphics& g) override {
            auto b = getLocalBounds().toFloat();
            g.setColour(juce::Colour(0xff171d2b));
            g.fillRoundedRectangle(b, 10.0f);
            float cx = b.getCentreX();
            g.setColour(juce::Colour(0xff05070d));
            g.fillRoundedRectangle(cx - 3, 8, 6, b.getHeight() - 26, 3);
            g.setColour(juce::Colour(0xff475569));
            for (int i = 0; i < 5; ++i) {
                float y = 12 + i * (b.getHeight() - 38) / 4.0f;
                g.fillEllipse(cx - 15, y, 4, 4);
                g.fillEllipse(cx + 11, y, 4, 4);
            }
            float leverY = on ? 12.0f : b.getHeight() - 32.0f;
            g.setColour(juce::Colour(0xffcbd5e1));
            g.drawLine(cx, b.getCentreY() - 6, cx, leverY, 4.0f);
            g.setColour(on ? juce::Colour(0xfff472b6) : juce::Colour(0xfff8fafc));
            g.fillRoundedRectangle(cx - 10, leverY - 7, 20, 14, 7);
            g.setColour(on ? juce::Colour(0xfff472b6) : juce::Colour(0xff94a3b8));
            g.setFont(11.0f);
            g.drawText("HYPER", getLocalBounds().removeFromBottom(14),
                       juce::Justification::centred);
        }
        void mouseDown(const juce::MouseEvent& e) override { set(e); }
        void mouseDrag(const juce::MouseEvent& e) override { set(e); }
        void set(const juce::MouseEvent& e) {
            bool n = e.y < getHeight() / 2;
            if (n != on) { on = n; repaint(); if (onChange) onChange(on); }
        }
    } hyperSwitch_;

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
