#pragma once
#include <juce_gui_basics/juce_gui_basics.h>

// Visual moderno estilo Neural DSP: fundo escuro profundo, acento
// ciano/violeta, knobs rotativos com arco luminoso, cards arredondados.
namespace bjd {
inline const juce::Colour bg{0xff0b0d12};
inline const juce::Colour panel{0xff151923};
inline const juce::Colour panelEdge{0xff232a3a};
inline const juce::Colour accent{0xff22d3ee};
inline const juce::Colour accent2{0xffa78bfa};
inline const juce::Colour text{0xffe8ecf4};
inline const juce::Colour muted{0xff8b94a7};
}

class BackgroundJDLookAndFeel : public juce::LookAndFeel_V4
{
public:
    BackgroundJDLookAndFeel()
    {
        setColour(juce::ResizableWindow::backgroundColourId, bjd::bg);
        setColour(juce::Label::textColourId, bjd::text);
        setColour(juce::ComboBox::backgroundColourId, bjd::panel);
        setColour(juce::ComboBox::textColourId, bjd::text);
        setColour(juce::ComboBox::outlineColourId, bjd::panelEdge);
        setColour(juce::ComboBox::arrowColourId, bjd::accent);
        setColour(juce::PopupMenu::backgroundColourId, bjd::panel);
        setColour(juce::PopupMenu::textColourId, bjd::text);
        setColour(juce::PopupMenu::highlightedBackgroundColourId, bjd::accent.withAlpha(0.25f));
        setColour(juce::TextButton::buttonColourId, bjd::panel);
        setColour(juce::TextButton::textColourOffId, bjd::text);
        setColour(juce::ToggleButton::textColourId, bjd::text);
        setColour(juce::ToggleButton::tickColourId, bjd::accent);
        setColour(juce::ToggleButton::tickDisabledColourId, bjd::muted);
        setColour(juce::TextEditor::backgroundColourId, bjd::panel);
        setColour(juce::TextEditor::textColourId, bjd::text);
        setColour(juce::TextEditor::outlineColourId, bjd::panelEdge);
    }

    void drawRotarySlider(juce::Graphics& g, int x, int y, int width, int height,
                          float sliderPos, float rotaryStartAngle, float rotaryEndAngle,
                          juce::Slider&) override
    {
        auto bounds = juce::Rectangle<float>((float)x, (float)y, (float)width, (float)height).reduced(4.0f);
        float radius = juce::jmin(bounds.getWidth(), bounds.getHeight()) / 2.0f;
        auto centre = bounds.getCentre();
        float angle = rotaryStartAngle + sliderPos * (rotaryEndAngle - rotaryStartAngle);

        // corpo do knob
        g.setColour(bjd::panel);
        g.fillEllipse(centre.x - radius, centre.y - radius, radius * 2, radius * 2);
        g.setColour(bjd::panelEdge);
        g.drawEllipse(centre.x - radius, centre.y - radius, radius * 2, radius * 2, 1.5f);

        // arco luminoso do valor
        juce::Path arc;
        arc.addCentredArc(centre.x, centre.y, radius - 3.0f, radius - 3.0f, 0.0f,
                          rotaryStartAngle, angle, true);
        juce::ColourGradient grad(bjd::accent, centre.x - radius, centre.y,
                                  bjd::accent2, centre.x + radius, centre.y, false);
        g.setGradientFill(grad);
        g.strokePath(arc, juce::PathStrokeType(3.0f, juce::PathStrokeType::curved,
                                               juce::PathStrokeType::rounded));

        // ponteiro
        juce::Point<float> pointer(centre.x + (radius - 9.0f) * std::sin(angle),
                                   centre.y - (radius - 9.0f) * std::cos(angle));
        g.setColour(bjd::text);
        g.fillEllipse(pointer.x - 2.5f, pointer.y - 2.5f, 5.0f, 5.0f);
    }

    void drawButtonBackground(juce::Graphics& g, juce::Button& button,
                              const juce::Colour&, bool highlighted, bool down) override
    {
        auto bounds = button.getLocalBounds().toFloat().reduced(1.0f);
        bool primary = button.getName() == "primary";
        if (primary) {
            juce::ColourGradient grad(bjd::accent, bounds.getX(), bounds.getY(),
                                      bjd::accent2, bounds.getRight(), bounds.getBottom(), false);
            g.setGradientFill(grad);
            g.fillRoundedRectangle(bounds, 10.0f);
            if (down) { g.setColour(juce::Colours::black.withAlpha(0.25f)); g.fillRoundedRectangle(bounds, 10.0f); }
        } else {
            g.setColour(highlighted ? bjd::panel.brighter(0.15f) : bjd::panel);
            g.fillRoundedRectangle(bounds, 10.0f);
            g.setColour(bjd::panelEdge);
            g.drawRoundedRectangle(bounds, 10.0f, 1.0f);
        }
    }

    void drawButtonText(juce::Graphics& g, juce::TextButton& button, bool, bool) override
    {
        g.setColour(button.getName() == "primary" ? juce::Colour(0xff0b0d12) : bjd::text);
        g.setFont(juce::FontOptions().withHeight(14.0f).withStyle(button.getName() == "primary" ? "Bold" : "Regular"));
        g.drawText(button.getButtonText(), button.getLocalBounds(), juce::Justification::centred);
    }

    void drawComboBox(juce::Graphics& g, int width, int height, bool,
                      int, int, int, int, juce::ComboBox& box) override
    {
        auto bounds = juce::Rectangle<float>(0, 0, (float)width, (float)height).reduced(1.0f);
        g.setColour(bjd::panel);
        g.fillRoundedRectangle(bounds, 8.0f);
        g.setColour(box.hasKeyboardFocus(false) ? bjd::accent : bjd::panelEdge);
        g.drawRoundedRectangle(bounds, 8.0f, 1.0f);
        juce::Path arrow;
        float ax = (float)width - 18.0f, ay = (float)height / 2.0f;
        arrow.addTriangle(ax, ay - 3.0f, ax + 8.0f, ay - 3.0f, ax + 4.0f, ay + 3.0f);
        g.setColour(bjd::accent);
        g.fillPath(arrow);
    }

    void drawToggleButton(juce::Graphics& g, juce::ToggleButton& button,
                          bool highlighted, bool) override
    {
        auto bounds = button.getLocalBounds().toFloat().reduced(1.0f);
        bool on = button.getToggleState();
        g.setColour(on ? bjd::accent.withAlpha(0.18f)
                       : (highlighted ? bjd::panel.brighter(0.12f) : bjd::panel));
        g.fillRoundedRectangle(bounds, 8.0f);
        g.setColour(on ? bjd::accent : bjd::panelEdge);
        g.drawRoundedRectangle(bounds, 8.0f, 1.0f);
        g.setColour(on ? bjd::text : bjd::muted);
        g.setFont(juce::FontOptions().withHeight(12.5f));
        g.drawText(button.getButtonText(), button.getLocalBounds(), juce::Justification::centred);
    }
};
