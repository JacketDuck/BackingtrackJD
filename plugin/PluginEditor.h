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


// Aba Sobre: mesmo conteudo do Android, fundo navy->violeta do editor.
class AboutView : public juce::Component
{
public:
    AboutView()
    {
        link_.setButtonText("github.com/JacketDuck/BackingtrackJD");
        link_.setURL(juce::URL("https://github.com/JacketDuck/BackingtrackJD"));
        link_.setColour(juce::HyperlinkButton::textColourId, bjd::accent);
        link_.setJustificationType(juce::Justification::centredLeft);
        addAndMakeVisible(link_);
    }
    void resized() override
    {
        auto area = getLocalBounds().reduced(28, 24);
        area.removeFromTop(126);           // titulo/descricao/versao/credito
        link_.setBounds(area.removeFromTop(26).withWidth(420));
    }
    void paint(juce::Graphics& g) override
    {
        auto bounds = getLocalBounds().toFloat();
        g.setColour(bjd::panel.withAlpha(0.72f));
        g.fillRoundedRectangle(bounds.reduced(1.0f), 12.0f);
        g.setColour(bjd::panelEdge);
        g.drawRoundedRectangle(bounds.reduced(1.0f), 12.0f, 1.0f);
        auto area = getLocalBounds().reduced(28, 24);
        auto line = [&] (const juce::String& s, float h, juce::Colour c,
                         bool bold = false, int height = 26)
        {
            g.setColour(c);
            g.setFont(juce::FontOptions().withHeight(h)
                          .withStyle(bold ? "Bold" : "Regular"));
            g.drawText(s, area.removeFromTop(height),
                       juce::Justification::centredLeft, true);
        };
        line("JD Backing", 34.0f, bjd::text, true, 44);
        line(juce::String::fromUTF8("Gerador procedural de backing tracks MIDI em math rock moderno + trap."),
             16.0f, bjd::text, false, 30);
        line(juce::String::fromUTF8("Vers\xc3\xa3o 0.2.0 \xc2\xb7 Licen\xc3\xa7" "a GPLv3 (open source)"),
             14.0f, bjd::muted);
        line("por Jacket Duck", 14.0f, bjd::muted);
        area.removeFromTop(26 + 18);       // link (componente) + respiro
        line("Recursos", 18.0f, bjd::accent, true, 32);
        const char* feats[] = {
            "Seed aleat\xc3\xb3ria de 64 bits a cada gera\xc3\xa7\xc3\xa3o (com trava de seed)",
            "Camadas e estilos independentes: melodia, acordes, baixo e bateria",
            "Presets de estilo e varia\xc3\xa7\xc3\xb5" "es A\xe2\x80\x93" "D na mesma seed",
            "Editor MIDI: mover, redimensionar, adicionar e apagar notas",
            "Exporta\xc3\xa7\xc3\xa3o MIDI e MP3, completa e por camada (stems)",
            "FX: corda f\xc3\xadsica Karplus-Strong criada do zero",
            "HYPER: a corda do FX num amp de alto ganho estilo Marshall",
            "Grooves: Trap, Rock, Math rock, Bossa math, Funk, Drill e Lo-fi",
            "Detec\xc3\xa7\xc3\xa3o de tom pela entrada de \xc3\xa1udio",
        };
        for (auto* f : feats)
            line(juce::String::fromUTF8("\xe2\x80\xa2  ") + juce::String::fromUTF8(f),
                 15.0f, bjd::text, false, 30);
    }
private:
    juce::HyperlinkButton link_;
    JUCE_DECLARE_NON_COPYABLE_WITH_LEAK_DETECTOR(AboutView)
};

class BackgroundJDEditor : public juce::AudioProcessorEditor,
                           public juce::DragAndDropContainer,
                           private juce::Timer
{
public:
    explicit BackgroundJDEditor(BackgroundJDProcessor& p);
    ~BackgroundJDEditor() override;
    void paint(juce::Graphics&) override;
    void resized() override;
    void timerCallback() override
    {
        pollKeyCapture();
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
    // Exportacao numa linha so: camada + formato + botao
    juce::Label exportLabel_;
    juce::ComboBox exportLayerCombo_, exportFormatCombo_;
    juce::TextButton exportButton_{"Exportar"};
    // Knobs avancados (oitavas + bass boost) dobrados atras deste botao
    juce::TextButton advancedButton_;
    bool advancedExpanded_ = false;
    // Deteccao de tom pela entrada de audio
    juce::Label detectLabel_;
    juce::TextButton detectButton_{"Detectar tom"};
    bool listening_ = false;          // captura em andamento
    bool captureStopping_ = false;    // timeout: esperando o audio soltar
    juce::int64 captureStartMs_ = 0;
    juce::int64 captureStopMs_ = 0;
    bool previewWasPlaying_ = false;  // preview pausado durante a escuta
    juce::Label presetLabel_, variationLabel_;
    // Abas Gerar | Editar MIDI | Sobre (identico ao Android)
    int tab_ = 0;
    TabBar tabBar_;
    MidiEditor midiEditor_{processor_};
    AboutView aboutView_;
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
    void applyPreset(int idx);
    void refreshVariation();
    void exportLayer(bool midi, int layer);   // layer -1 = completo
    void refreshAdvanced();                   // visibilidade/texto do Avancado
    void startKeyDetect();
    void pollKeyCapture();
    void finishKeyDetect();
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
        juce::String id;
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
