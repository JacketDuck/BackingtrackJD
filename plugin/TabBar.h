#pragma once
#include <juce_gui_basics/juce_gui_basics.h>
#include "LookAndFeel.h"

// Barra de abas estilo navegador (Chrome): barra escura, aba ativa com
// cantos superiores arredondados e base alargada fundida ao conteudo
// (sem borda inferior), aba inativa translucida com separador fino.
// Gemeo do TabsView.java do Android: mesma geometria e cores relativas.
class TabBar : public juce::Component
{
public:
    std::function<void(int)> onChange;

    TabBar()
    {
        setMouseCursor(juce::MouseCursor::PointingHandCursor);
    }

    void setSelected(int idx)
    {
        if (selected_ != idx) { selected_ = idx; repaint(); }
    }
    int selected() const { return selected_; }

    void paint(juce::Graphics& g) override
    {
        auto bounds = getLocalBounds().toFloat();
        // barra escura atras das abas
        g.setColour(juce::Colour(0xff070b16));
        g.fillRoundedRectangle(bounds.withTrimmedBottom(-10.0f), 10.0f);
        // linha inferior da barra (a aba ativa cobre o trecho dela)
        g.setColour(bjd::panelEdge.withAlpha(0.8f));
        g.fillRect(bounds.getX(), bounds.getBottom() - 1.0f, bounds.getWidth(), 1.0f);

        // inativa primeiro (fica atras), ativa por cima
        for (int pass = 0; pass < 2; ++pass)
            for (int i = 0; i < 3; ++i)
                if ((i == selected_) == (pass == 1))
                    drawTab(g, i);
    }

    void mouseMove(const juce::MouseEvent& e) override
    {
        int h = tabAt(e.position);
        if (h != hover_) { hover_ = h; repaint(); }
    }
    void mouseExit(const juce::MouseEvent&) override
    {
        if (hover_ != -1) { hover_ = -1; repaint(); }
    }
    void mouseDown(const juce::MouseEvent& e) override
    {
        int i = tabAt(e.position);
        if (i >= 0 && i != selected_) {
            selected_ = i;
            repaint();
            if (onChange) onChange(i);
        }
    }

private:
    int selected_ = 0;
    int hover_ = -1;
    const char* labels_[3] = { "Gerar", "Editar MIDI", "Sobre" };

    juce::Rectangle<float> tabRect(int i) const
    {
        float w = (float)getWidth(), h = (float)getHeight();
        float tabW = juce::jmin((w - 16.0f) / 3.0f, 272.0f);
        float x = 8.0f + i * (tabW - 6.0f);   // leve sobreposicao do flare
        return { x, 6.0f, tabW, h - 6.0f };
    }

    int tabAt(juce::Point<float> p) const
    {
        // ativa tem prioridade na area de sobreposicao
        if (tabRect(selected_).contains(p)) return selected_;
        for (int i = 0; i < 3; ++i)
            if (i != selected_ && tabRect(i).contains(p)) return i;
        return -1;
    }

    // Forma da aba: topo arredondado, laterais descendo e base alargando
    // com curva concava (flare) ate a linha inferior da barra.
    static juce::Path tabPath(juce::Rectangle<float> r)
    {
        const float flare = 10.0f, rad = 10.0f;
        float x = r.getX(), y = r.getY(), right = r.getRight(), bottom = r.getBottom();
        juce::Path p;
        p.startNewSubPath(x, bottom);
        p.quadraticTo(x + flare, bottom, x + flare, bottom - flare);
        p.lineTo(x + flare, y + rad);
        p.quadraticTo(x + flare, y, x + flare + rad, y);
        p.lineTo(right - flare - rad, y);
        p.quadraticTo(right - flare, y, right - flare, y + rad);
        p.lineTo(right - flare, bottom - flare);
        p.quadraticTo(right - flare, bottom, right, bottom);
        p.closeSubPath();
        return p;
    }

    void drawTab(juce::Graphics& g, int i)
    {
        auto r = tabRect(i);
        bool active = i == selected_;
        if (!active) r = r.withTrimmedTop(3.0f);   // inativa um pouco mais baixa
        auto path = tabPath(r);

        if (active) {
            // funde com o conteudo: gradiente proximo ao fundo da tela,
            // sem borda inferior
            juce::ColourGradient grad(juce::Colour(0xff1e2a4a), r.getX(), r.getY(),
                                      juce::Colour(0xff141e38), r.getX(), r.getBottom(), false);
            g.setGradientFill(grad);
            g.fillPath(path);
            // contorno lateral/superior sutil
            g.setColour(bjd::panelEdge.withAlpha(0.9f));
            g.strokePath(path, juce::PathStrokeType(1.0f));
            // acento ciano->violeta no topo
            juce::Path top;
            top.startNewSubPath(r.getX() + 16.0f, r.getY() + 1.2f);
            top.lineTo(r.getRight() - 16.0f, r.getY() + 1.2f);
            juce::ColourGradient acc(bjd::accent, r.getX(), 0,
                                     bjd::accent2, r.getRight(), 0, false);
            g.setGradientFill(acc);
            g.strokePath(top, juce::PathStrokeType(2.4f, juce::PathStrokeType::curved,
                                                   juce::PathStrokeType::rounded));
        } else {
            bool hover = hover_ == i;
            g.setColour(juce::Colour(hover ? 0xcc1a2236 : 0x99121828));
            g.fillPath(path);
            // separador fino na borda direita da inativa
            g.setColour(bjd::panelEdge.withAlpha(0.7f));
            float sx = r.getRight() - 10.0f;
            g.fillRect(sx, r.getY() + 10.0f, 1.0f, r.getHeight() - 20.0f);
        }

        // favicon (ponto) + rotulo, grupo centralizado
        juce::Font font(juce::FontOptions().withHeight(14.0f)
                            .withStyle(active ? "Bold" : "Regular"));
        g.setFont(font);
        float textW = juce::GlyphArrangement::getStringWidth(font, labels_[i]);
        float groupW = 9.0f + 8.0f + textW;
        float gx = r.getCentreX() - groupW / 2.0f;
        float cy = r.getY() + r.getHeight() / 2.0f + 1.0f;
        g.setColour(active ? bjd::accent : bjd::muted.withAlpha(0.8f));
        g.fillEllipse(gx, cy - 4.5f, 9.0f, 9.0f);
        g.setColour(active ? bjd::text : bjd::muted);
        g.drawText(labels_[i],
                   juce::Rectangle<float>(gx + 17.0f, r.getY(), textW + 2.0f, r.getHeight()),
                   juce::Justification::centredLeft);
    }

    JUCE_DECLARE_NON_COPYABLE_WITH_LEAK_DETECTOR(TabBar)
};
