package com.backgroundjd.app;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;


import java.io.File;
import java.io.FileOutputStream;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** JD Backing Android: mesmas funcoes do plugin VST3. */
public class MainActivity extends Activity {
    static final int BG = 0xFF0B0D12, PANEL = 0xFF151923, EDGE = 0xFF232A3A;
    static final int ACCENT = 0xFF22D3EE, ACCENT2 = 0xFFA78BFA;
    static final int TEXT = 0xFFE8ECF4, MUTED = 0xFF8B94A7;

    Generator.Params params = new Generator.Params();
    Generator.Loop loop;
    boolean seedLocked = false;
    TextView seedLabel, statusLabel;
    PianoRollView pianoRoll;
    KnobView bassOctKnob, chordOctKnob, melodyOctKnob, complexityKnob, boostKnob, humanizeKnob;
    SeekBar progressBar;
    volatile Generator.Loop liveLoop;
    Button playButton, editorPlayButton;
    volatile boolean playing = false;
    Thread audioThread;
    AudioTrack audioTrack;
    SecureRandom secureRandom = new SecureRandom();

    Spinner modeSp, drumsSp, bassSp, chordsSp, melodySp, rootSp, scaleSp, meterSp, presetSp;
    int variation = 1; // 0=A 1=B(base) 2=C 3=D, mesma seed
    Button[] variationButtons = new Button[4];
    boolean applyingPreset = false;
    Spinner bassOctSp, chordOctSp, melodyOctSp;
    Spinner exportLayerSp, exportFormatSp;
    Button detectKeyButton;
    volatile boolean detectingKey = false;
    volatile boolean cancelDetect = false;
    boolean previewPausedForDetect = false;
    String detectStatusOverride = null;
    long detectStatusUntilMs = 0;
    static final int REQ_RECORD_AUDIO = 42;
    SeekBar complexityBar, boostBar, humanizeBar, bpmBar;
    TextView bpmLabel;
    CheckBox[] layerChecks = new CheckBox[4];
    CheckBox lockCheck;
    CheckBox fxCheck;
    volatile boolean fxEnabled;
    volatile boolean hyperEnabled;
    double ampHp, ampPre, ampPost, ampCab, ampPres;
    BladeSwitchView hyperSwitchRef;
    // Aba Editar MIDI (identico ao plugin)
    boolean edited = false;
    int currentTab = 0;
    TabsView tabsView;
    Button[] editorLayerButtons = new Button[5];
    LinearLayout genContainer, editorContainer, aboutContainer;
    MidiEditorView midiEditor;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        params.seed = secureRandom.nextLong();
        buildUi();
        regenerate();
    }

    GradientDrawable rounded(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(24f); g.setStroke(2, stroke);
        return g;
    }
    TextView label(String text, int size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(size); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    Button button(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text); b.setAllCaps(false); b.setTextSize(14);
        if (primary) {
            GradientDrawable g = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT, new int[]{ACCENT, ACCENT2});
            g.setCornerRadius(24f);
            b.setBackground(g); b.setTextColor(BG);
            b.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            b.setBackground(rounded(PANEL, EDGE)); b.setTextColor(TEXT);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
        lp.setMargins(dp(4), dp(4), dp(4), dp(4));
        b.setLayoutParams(lp);
        return b;
    }
    int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    Spinner spinner(LinearLayout parent, String name, String[] items, int selected) {
        return spinner(parent, name, items, selected, 1f);
    }
    Spinner spinner(LinearLayout parent, String name, String[] items, int selected, float weight) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, weight);
        lp.setMargins(dp(4), dp(2), dp(4), dp(2));
        col.setLayoutParams(lp);
        col.addView(label(name, 12, MUTED, false));
        Spinner sp = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, items);
        sp.setAdapter(ad);
        sp.setSelection(selected);
        sp.setBackground(rounded(PANEL, EDGE));
        col.addView(sp);
        parent.addView(col);
        return sp;
    }
    SeekBar slider(LinearLayout parent, String name, int value) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), dp(2), dp(4), dp(2));
        col.setLayoutParams(lp);
        col.addView(label(name, 12, MUTED, false));
        SeekBar bar = new SeekBar(this);
        bar.setMax(100); bar.setProgress(value);
        col.addView(bar);
        parent.addView(col);
        return bar;
    }
    LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        parent.addView(r);
        return r;
    }

    void buildUi() {
        ScrollView scroll = new ScrollView(this);
        android.graphics.drawable.GradientDrawable bgGrad =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        new int[]{0xFF0B1020, 0xFF16203A, 0xFF241543, 0xFF0A0E18});
        scroll.setBackground(bgGrad);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(14), dp(14), dp(14), dp(14));
        scroll.addView(root);

        root.addView(label("JD Backing", 30, TEXT, true));
        seedLabel = label("", 12, MUTED, false);
        root.addView(seedLabel);

        tabsView = new TabsView(this);
        tabsView.setListener(this::setTab);
        LinearLayout.LayoutParams tabsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        tabsLp.setMargins(0, dp(6), 0, 0);
        tabsView.setLayoutParams(tabsLp);
        root.addView(tabsView);
        genContainer = new LinearLayout(this);
        genContainer.setOrientation(LinearLayout.VERTICAL);
        root.addView(genContainer);
        editorContainer = new LinearLayout(this);
        editorContainer.setOrientation(LinearLayout.VERTICAL);
        editorContainer.setVisibility(View.GONE);
        root.addView(editorContainer);
        aboutContainer = new LinearLayout(this);
        aboutContainer.setOrientation(LinearLayout.VERTICAL);
        aboutContainer.setVisibility(View.GONE);
        root.addView(aboutContainer);
        LinearLayout outerRoot = root;
        root = genContainer; // tudo abaixo e a tela Gerar, intacta

        LinearLayout buttons = row(root);
        Button generate = button("GERAR NOVO", true);
        generate.setOnClickListener(v -> {
            if (!seedLocked) params.seed = secureRandom.nextLong();
            regenerate(true);
        });
        buttons.addView(generate);
        playButton = button("▶ Tocar", false);
        playButton.setOnClickListener(v -> togglePlay());
        buttons.addView(playButton);

        LinearLayout buttons2 = row(root);
        Button apply = button("Aplicar na mesma seed", false);
        apply.setOnClickListener(v -> regenerate(true));
        buttons2.addView(apply);
        lockCheck = new CheckBox(this);
        lockCheck.setText("Travar seed"); lockCheck.setTextColor(TEXT);
        lockCheck.setOnCheckedChangeListener((b, checked) -> seedLocked = checked);
        buttons2.addView(lockCheck);

        LinearLayout layers = row(root);
        String[] layerNames = {"Melodia", "Acordes", "Baixo", "Bateria"};
        for (int i = 0; i < 4; i++) {
            CheckBox cb = new CheckBox(this);
            cb.setText(layerNames[i]); cb.setTextColor(TEXT); cb.setChecked(true);
            cb.setTextSize(12);
            layerChecks[i] = cb;
            layers.addView(cb, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1.15f));
        }
        fxCheck = new CheckBox(this);
        fxCheck.setText("FX");
        fxCheck.setTextColor(0xFFA78BFA);
        fxCheck.setTextSize(12);
        fxCheck.setOnCheckedChangeListener((b, checked) -> {
            fxEnabled = checked;
            if (hyperSwitchRef != null) hyperSwitchRef.setEnabledSwitch(checked);
        });
        layers.addView(fxCheck, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0.7f));
        BladeSwitchView hyper = new BladeSwitchView(this);
        hyperSwitchRef = hyper;
        hyper.setEnabledSwitch(false);
        hyper.setListener(on -> hyperEnabled = on);
        layers.addView(hyper, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout presetRow = row(root);
        presetSp = spinner(presetRow, "Preset", new String[]{"Personalizado",
                "Trap melancolico", "Math rock limpo", "Hyper pesado", "Lo-fi espacado"}, 0);
        LinearLayout varCol = new LinearLayout(this);
        varCol.setOrientation(LinearLayout.VERTICAL);
        varCol.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1.2f));
        varCol.addView(label("Variacao (mesma seed)", 12, MUTED, false));
        LinearLayout varRow = new LinearLayout(this);
        varRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] varNames = {"A", "B", "C", "D"};
        for (int i = 0; i < 4; i++) {
            final int vi = i;
            Button vb = button(varNames[i], i == variation);
            vb.setOnClickListener(v -> { variation = vi; refreshVariation(); regenerate(true); });
            variationButtons[i] = vb;
            varRow.addView(vb);
        }
        varCol.addView(varRow);
        presetRow.addView(varCol);

        LinearLayout r1 = row(root);
        modeSp = spinner(r1, "Modo", new String[]{"Backing (so a base)", "Full (com guitarra)"}, 0);
        drumsSp = spinner(r1, "Bateria", new String[]{"Trap", "Rock", "MathRock",
                "Bossa math", "Funk", "Drill", "Lo-fi"}, 0);
        bassSp = spinner(r1, "Baixo", new String[]{"808 trap", "Sustentado", "Groove"}, 0);
        LinearLayout r2 = row(root);
        chordsSp = spinner(r2, "Acordes", new String[]{"Arpejo", "Sustentado", "Stabs"}, 0);
        melodySp = spinner(r2, "Melodia", new String[]{"Espacada", "Tapping", "Desligada"}, 0);
        rootSp = spinner(r2, "Tom", new String[]{"Do","Do#","Re","Re#","Mi","Fa","Fa#","Sol","Sol#","La","La#","Si"}, 4);
        LinearLayout r3 = row(root);
        scaleSp = spinner(r3, "Escala", new String[]{"Maior","Menor natural","Menor harmonica","Dorico","Frigio","Lidio","Mixolidio"}, 1);
        meterSp = spinner(r3, "Compasso", new String[]{"4/4","7/8","5/4","6/8","3/4"}, 0);
        LinearLayout detectCol = new LinearLayout(this);
        detectCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams detectLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        detectLp.setMargins(dp(4), dp(2), dp(4), dp(2));
        detectCol.setLayoutParams(detectLp);
        detectCol.addView(label("Microfone", 12, MUTED, false));
        detectKeyButton = button("Detectar tom", false);
        detectKeyButton.setTextSize(13);
        detectKeyButton.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams detectBtnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        detectKeyButton.setLayoutParams(detectBtnLp);
        detectKeyButton.setOnClickListener(v -> onDetectKeyClicked());
        detectCol.addView(detectKeyButton);
        r3.addView(detectCol);
        // Complexidade e Humanizacao sempre visiveis (mesmo tamanho de knob de antes)
        LinearLayout knobRow2 = row(root);
        complexityKnob = new KnobView(this, "COMPLEXIDADE", 0, 100, 35);
        humanizeKnob = new KnobView(this, "HUMANIZACAO", 0, 100, 15);
        knobRow2.addView(new View(this), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0.5f));
        for (KnobView k : new KnobView[]{complexityKnob, humanizeKnob})
            knobRow2.addView(k, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        knobRow2.addView(new View(this), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 0.5f));
        // Avancado dobravel (fechado por padrao): oitavas + bass boost.
        // So muda a visibilidade; as views/valores sao os mesmos.
        Button advancedToggle = button("Avan\u00e7ado \u25b8", false);
        advancedToggle.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        advancedToggle.setPadding(dp(14), 0, dp(14), 0);
        LinearLayout.LayoutParams advLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        advLp.setMargins(dp(4), dp(2), dp(4), dp(2));
        advancedToggle.setLayoutParams(advLp);
        root.addView(advancedToggle);
        LinearLayout advancedBox = new LinearLayout(this);
        advancedBox.setOrientation(LinearLayout.VERTICAL);
        advancedBox.setVisibility(View.GONE);
        root.addView(advancedBox);
        advancedToggle.setOnClickListener(v -> {
            boolean open = advancedBox.getVisibility() != View.VISIBLE;
            advancedBox.setVisibility(open ? View.VISIBLE : View.GONE);
            advancedToggle.setText(open ? "Avan\u00e7ado \u25be" : "Avan\u00e7ado \u25b8");
        });
        LinearLayout knobRow1 = row(advancedBox);
        bassOctKnob = new KnobView(this, "OIT. BAIXO", -2, 1, -1);
        chordOctKnob = new KnobView(this, "OIT. ACORDES", -2, 1, -1);
        melodyOctKnob = new KnobView(this, "OIT. MELODIA", -2, 1, -1);
        for (KnobView k : new KnobView[]{bassOctKnob, chordOctKnob, melodyOctKnob})
            knobRow1.addView(k, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout knobRow3 = row(advancedBox);
        boostKnob = new KnobView(this, "BASS BOOST", 0, 100, 100);
        knobRow3.addView(new View(this), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        knobRow3.addView(boostKnob, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        knobRow3.addView(new View(this), new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        for (KnobView k : new KnobView[]{bassOctKnob, chordOctKnob, melodyOctKnob,
                complexityKnob, boostKnob, humanizeKnob})
            k.setListener(v -> regenerate());

        bpmLabel = label("Andamento: 152 BPM", 12, MUTED, false);
        root.addView(bpmLabel);
        bpmBar = new SeekBar(this);
        bpmBar.setMax(100); bpmBar.setProgress(52);
        bpmBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean u) {
                bpmLabel.setText("Andamento: " + (100 + p) + " BPM");
                if (u) regenerate();
            }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
        });
        root.addView(bpmBar);

        // Exportacao simplificada: camada + formato + Compartilhar, um bloco so
        root.addView(label("Exportar", 12, MUTED, false));
        LinearLayout exports = row(root);
        exports.setGravity(Gravity.BOTTOM);
        exportLayerSp = spinner(exports, "Camada", new String[]{"Completo",
                "Melodia", "Acordes", "Baixo", "Bateria"}, 0, 1.25f);
        exportFormatSp = spinner(exports, "Formato", new String[]{"MIDI", "MP3"}, 0, 0.85f);
        Button shareBtn = button("Compartilhar", true);
        shareBtn.setTextSize(13);
        shareBtn.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams shareLp = new LinearLayout.LayoutParams(0, dp(48), 1.35f);
        shareLp.setMargins(dp(4), dp(2), dp(4), dp(2));
        shareBtn.setLayoutParams(shareLp);
        shareBtn.setOnClickListener(v -> shareExport());
        exports.addView(shareBtn);

        statusLabel = label("", 12, MUTED, false);
        root.addView(statusLabel);
        pianoRoll = new PianoRollView(this);
        root.addView(pianoRoll);
        progressBar = new SeekBar(this);
        progressBar.setMax(1000);
        progressBar.setEnabled(false);
        root.addView(progressBar);

        // --- Aba Editar MIDI ---
        LinearLayout layerRow = row(editorContainer);
        String[] editorLayers = {"Todas", "Melodia", "Acordes", "Baixo", "Bateria"};
        for (int i = 0; i < 5; i++) {
            final int li = i;
            Button b = button(editorLayers[i], i == 0);
            b.setTextSize(12);
            b.setOnClickListener(v -> { midiEditor.setLayerFilter(li - 1); refreshTabs(); });
            editorLayerButtons[i] = b;
            layerRow.addView(b);
        }
        LinearLayout actionRow = row(editorContainer);
        Button editorGenerate = button("GERAR NOVO", true);
        editorGenerate.setOnClickListener(v -> {
            if (!seedLocked) params.seed = secureRandom.nextLong();
            regenerate(true);
        });
        actionRow.addView(editorGenerate);
        editorPlayButton = button("▶ Tocar", false);
        editorPlayButton.setOnClickListener(v -> togglePlay());
        actionRow.addView(editorPlayButton);
        Button deleteBtn = button("Apagar nota", false);
        deleteBtn.setOnClickListener(v -> midiEditor.deleteSelected());
        actionRow.addView(deleteBtn);
        Button undoBtn = button("Desfazer", false);
        undoBtn.setOnClickListener(v -> midiEditor.undo());
        actionRow.addView(undoBtn);
        Button zoomOut = button("Zoom -", false);
        zoomOut.setOnClickListener(v -> midiEditor.setZoom(midiEditor.zoom / 2));
        actionRow.addView(zoomOut);
        Button zoomIn = button("Zoom +", false);
        zoomIn.setOnClickListener(v -> midiEditor.setZoom(midiEditor.zoom * 2));
        actionRow.addView(zoomIn);
        editorContainer.addView(label("Arraste a nota pra mover (tempo e altura) · borda direita "
                + "muda a duracao · toque duplo adiciona nota", 12, MUTED, false));
        midiEditor = new MidiEditorView(this);
        midiEditor.listener = new MidiEditorView.Listener() {
            public void onEdited(Generator.Loop editedLoop) {
                edited = true;
                loop = editedLoop;
                liveLoop = MidiEditorView.copyLoop(editedLoop);
                pianoRoll.setLoop(loop);
                refreshSeedLabel();
                statusLabel.setText("Loop editado manualmente.");
            }
            public void onPreviewNote(int pitch, int channel, int velocity) {
                playPreviewNote(pitch, channel, velocity);
            }
        };
        editorContainer.addView(midiEditor);

        // --- Aba Sobre (identico ao plugin) ---
        LinearLayout aboutPanel = new LinearLayout(this);
        aboutPanel.setOrientation(LinearLayout.VERTICAL);
        aboutPanel.setBackground(rounded(PANEL, EDGE));
        aboutPanel.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout.LayoutParams aboutLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        aboutLp.setMargins(0, dp(10), 0, 0);
        aboutPanel.setLayoutParams(aboutLp);
        aboutContainer.addView(aboutPanel);
        aboutPanel.addView(label("JD Backing", 26, TEXT, true));
        aboutPanel.addView(label("Gerador procedural de backing tracks MIDI em "
                + "math rock moderno + trap.", 15, TEXT, false));
        aboutPanel.addView(label("Vers\u00e3o 0.2.0 \u00b7 Licen\u00e7a GPLv3 (open source)",
                13, MUTED, false));
        aboutPanel.addView(label("por Jacket Duck", 13, MUTED, false));
        TextView repoLink = label("github.com/JacketDuck/BackingtrackJD", 14, ACCENT, false);
        repoLink.setPaintFlags(repoLink.getPaintFlags()
                | android.graphics.Paint.UNDERLINE_TEXT_FLAG);
        repoLink.setPadding(0, dp(4), 0, dp(10));
        repoLink.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://github.com/JacketDuck/BackingtrackJD"))));
        aboutPanel.addView(repoLink);
        aboutPanel.addView(label("Recursos", 17, ACCENT, true));
        String[] feats = {
            "Seed aleat\u00f3ria de 64 bits a cada gera\u00e7\u00e3o (com trava de seed)",
            "Camadas e estilos independentes: melodia, acordes, baixo e bateria",
            "Presets de estilo e varia\u00e7\u00f5es A\u2013D na mesma seed",
            "Editor MIDI: mover, redimensionar, adicionar e apagar notas",
            "Exporta\u00e7\u00e3o MIDI e MP3, completa e por camada (stems)",
            "Grooves: Trap, Rock, Math rock, Bossa math, Funk, Drill e Lo-fi",
            "Detec\u00e7\u00e3o de tom pelo microfone",
            "FX: corda f\u00edsica Karplus-Strong criada do zero",
            "HYPER: a corda do FX num amp de alto ganho estilo Marshall",
        };
        for (String f : feats) {
            TextView tv = label("\u2022  " + f, 14, TEXT, false);
            tv.setPadding(0, dp(3), 0, dp(3));
            aboutPanel.addView(tv);
        }

        setContentView(scroll);
        attachLiveListeners();
    }

    void refreshVariation() {
        for (int i = 0; i < 4; i++) {
            Button b = variationButtons[i];
            if (b == null) continue;
            if (i == variation) {
                GradientDrawable g = new GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT, new int[]{ACCENT, ACCENT2});
                g.setCornerRadius(24f);
                b.setBackground(g); b.setTextColor(BG);
            } else {
                b.setBackground(rounded(PANEL, EDGE)); b.setTextColor(TEXT);
            }
        }
    }

    void applyPreset(int idx) {
        if (idx <= 0) return;
        // modo, bateria, baixo, acordes, melodia, complexidade, bpm, humanizacao, bassBoost, fx, hyper
        Object[][] presets = {
            {},
            {0, 0, 0, 1, 0, 25, 145, 15, 100, true, false},   // Trap melancolico
            {0, 2, 2, 0, 0, 55, 160, 10, 70, true, false},    // Math rock limpo
            {1, 2, 2, 2, 1, 70, 165, 8, 90, true, true},      // Hyper pesado
            {0, 1, 1, 1, 0, 15, 110, 35, 60, true, false},    // Lo-fi espacado
        };
        Object[] pr = presets[idx];
        applyingPreset = true;
        modeSp.setSelection((Integer) pr[0]);
        drumsSp.setSelection((Integer) pr[1]);
        bassSp.setSelection((Integer) pr[2]);
        chordsSp.setSelection((Integer) pr[3]);
        melodySp.setSelection((Integer) pr[4]);
        complexityKnob.setValue((Integer) pr[5]);
        bpmBar.setProgress((Integer) pr[6] - 100);
        bpmLabel.setText("Andamento: " + pr[6] + " BPM");
        humanizeKnob.setValue((Integer) pr[7]);
        boostKnob.setValue((Integer) pr[8]);
        fxCheck.setChecked((Boolean) pr[9]);
        if (hyperSwitchRef != null) hyperSwitchRef.setOn((Boolean) pr[9] && (Boolean) pr[10]);
        applyingPreset = false;
        regenerate(true);
    }

    void attachLiveListeners() {
        android.widget.AdapterView.OnItemSelectedListener spinnerListener =
                new android.widget.AdapterView.OnItemSelectedListener() {
                    public void onItemSelected(android.widget.AdapterView<?> parent,
                                               View view, int pos, long id) { regenerate(); }
                    public void onNothingSelected(android.widget.AdapterView<?> parent) {}
                };
        for (Spinner sp : new Spinner[]{modeSp, drumsSp, bassSp, chordsSp, melodySp,
                rootSp, scaleSp, meterSp})
            sp.setOnItemSelectedListener(spinnerListener);
        SeekBar.OnSeekBarChangeListener barListener = new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int p, boolean user) {
                if (user) regenerate();
            }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
        };
        presetSp.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int pos, long id) {
                if (!applyingPreset) applyPreset(pos);
            }
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        for (CheckBox cb : layerChecks)
            cb.setOnCheckedChangeListener((b, checked) -> regenerate());
    }

    void readParams() {
        params.mode = modeSp.getSelectedItemPosition();
        params.drumStyle = drumsSp.getSelectedItemPosition();
        params.bassStyle = bassSp.getSelectedItemPosition();
        params.chordStyle = chordsSp.getSelectedItemPosition();
        params.melodyStyle = melodySp.getSelectedItemPosition();
        params.rootNote = rootSp.getSelectedItemPosition();
        params.scale = scaleSp.getSelectedItemPosition();
        int[][] meters = {{4,4},{7,8},{5,4},{6,8},{3,4}};
        int m = meterSp.getSelectedItemPosition();
        params.beatsPerBar = meters[m][0]; params.beatUnit = meters[m][1];
        params.bassOctave = Math.round(bassOctKnob.getValue());
        params.chordOctave = Math.round(chordOctKnob.getValue());
        params.melodyOctave = Math.round(melodyOctKnob.getValue());
        double[] varOffset = {-0.20, 0.0, 0.18, 0.35};
        params.complexity = Math.max(0.0, Math.min(1.0,
                complexityKnob.getValue() / 100.0 + varOffset[variation]));
        params.bassBoost = boostKnob.getValue() / 100.0;
        params.humanize = humanizeKnob.getValue() / 100.0;
        params.bpm = 100 + bpmBar.getProgress();
        for (int i = 0; i < 4; i++) params.layers[i] = layerChecks[i].isChecked();
    }

    void refreshSeedLabel() {
        seedLabel.setText("Seed: " + params.seed + (edited
                ? "  • editado (GERAR NOVO volta ao gerado)"
                : "  (cada GERAR NOVO sorteia outra)"));
    }
    void setTab(int tab) {
        currentTab = tab;
        genContainer.setVisibility(tab == 0 ? View.VISIBLE : View.GONE);
        editorContainer.setVisibility(tab == 1 ? View.VISIBLE : View.GONE);
        aboutContainer.setVisibility(tab == 2 ? View.VISIBLE : View.GONE);
        if (tab == 1 && loop != null) midiEditor.setLoop(loop);
        refreshTabs();
    }
    void refreshTabs() {
        if (tabsView != null) tabsView.setSelected(currentTab);
        for (int i = 0; i < 5; i++)
            if (editorLayerButtons[i] != null)
                styleTabButton(editorLayerButtons[i], midiEditor != null && i - 1 == midiEditor.layerFilter);
    }
    void styleTabButton(Button b, boolean active) {
        if (b == null) return;
        if (active) {
            GradientDrawable g = new GradientDrawable(
                    GradientDrawable.Orientation.LEFT_RIGHT, new int[]{ACCENT, ACCENT2});
            g.setCornerRadius(24f);
            b.setBackground(g); b.setTextColor(BG);
            b.setTypeface(Typeface.DEFAULT_BOLD);
        } else {
            b.setBackground(rounded(PANEL, EDGE)); b.setTextColor(TEXT);
            b.setTypeface(Typeface.DEFAULT);
        }
    }

    void regenerate() { regenerate(false); }
    void regenerate(boolean force) {
        if (modeSp != null) readParams();
        if (edited && !force) {
            // nao regenera por cima da edicao manual
            if (loop != null) { loop.params.bpm = params.bpm; liveLoop = MidiEditorView.copyLoop(loop); }
            refreshSeedLabel();
            return;
        }
        edited = false;
        loop = Generator.generate(params);
        liveLoop = loop;
        if (midiEditor != null) { midiEditor.undoStack.clear(); midiEditor.setLoop(loop); }
        refreshSeedLabel();
        if (pianoRoll != null) pianoRoll.setLoop(loop);
        int notes = 0;
        for (Generator.Track t : loop.tracks) notes += t.notes.size();
        statusLabel.setText("Loop gerado: " + notes + " notas, " + params.bpm + " BPM.");
        if (detectStatusOverride != null) {
            if (System.currentTimeMillis() < detectStatusUntilMs)
                statusLabel.setText(detectStatusOverride);
            else detectStatusOverride = null;
        }
    }

    void shareExport() {
        if (loop == null) return;
        int layerPos = exportLayerSp.getSelectedItemPosition(); // 0=Completo, 1..4=camada
        int layer = layerPos - 1; // -1 completo; 0 Melodia 1 Acordes 2 Baixo 3 Bateria
        boolean mp3 = exportFormatSp.getSelectedItemPosition() == 1;
        String[] layerFiles = {"melodia", "acordes", "baixo", "bateria"};
        String name = "jd-backing" + (layer >= 0 ? "-" + layerFiles[layer] : "")
                + (mp3 ? ".mp3" : ".mid");
        if (mp3) shareFile(name, renderMp3(loop, layer), "audio/mpeg");
        else shareFile(name, Generator.midiBytes(loop, layer), "audio/midi");
    }

    // ---- Detectar tom pelo microfone ----
    void onDetectKeyClicked() {
        if (detectingKey) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                    REQ_RECORD_AUDIO);
            return;
        }
        startKeyDetection();
    }

    @Override public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != REQ_RECORD_AUDIO) return;
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startKeyDetection();
        } else {
            statusLabel.setText("Permiss\u00e3o de microfone negada; tom n\u00e3o alterado.");
            Toast.makeText(this, "Sem permiss\u00e3o de microfone n\u00e3o d\u00e1 pra detectar o tom.",
                    Toast.LENGTH_LONG).show();
        }
    }

    void startKeyDetection() {
        if (detectingKey) return;
        detectingKey = true;
        cancelDetect = false;
        // Pausa o preview pra o microfone nao ouvir o proprio app; nao retoma
        // sozinho depois (o usuario aperta Tocar de novo se quiser).
        previewPausedForDetect = playing;
        if (playing) stopAudio();
        detectKeyButton.setEnabled(false);
        detectKeyButton.setText("Ouvindo\u2026");
        statusLabel.setText("Ouvindo o microfone por ~4s, toque/cante a base"
                + (previewPausedForDetect ? " (preview pausado)." : "."));
        new Thread(this::captureAndDetectKey).start();
    }

    void captureAndDetectKey() {
        float[] samples = null;
        int sampleRate = 44100;
        String error = null;
        AudioRecord recorder = null;
        try {
            for (int rate : new int[]{44100, 48000, 16000}) {
                int minBuf = AudioRecord.getMinBufferSize(rate,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (minBuf <= 0) continue;
                AudioRecord rec = new AudioRecord(MediaRecorder.AudioSource.MIC, rate,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                        Math.max(minBuf, rate)); // ~0,5s de buffer
                if (rec.getState() == AudioRecord.STATE_INITIALIZED) {
                    recorder = rec; sampleRate = rate; break;
                }
                rec.release();
            }
            if (recorder == null) {
                error = "N\u00e3o consegui abrir o microfone; tom n\u00e3o alterado.";
            } else {
                int total = sampleRate * 4; // ~4 segundos
                short[] pcm = new short[total];
                int read = 0;
                recorder.startRecording();
                while (read < total && !cancelDetect) {
                    int n = recorder.read(pcm, read, total - read);
                    if (n < 0) { error = "Erro lendo o microfone; tom n\u00e3o alterado."; break; }
                    read += n;
                }
                try { recorder.stop(); } catch (Exception ignored) {}
                if (error == null && !cancelDetect) {
                    if (read < sampleRate) { // menos de 1s util
                        error = "Captura curta demais; tom n\u00e3o alterado.";
                    } else {
                        samples = new float[read];
                        for (int i = 0; i < read; i++) samples[i] = pcm[i] / 32768f;
                    }
                }
            }
        } catch (SecurityException e) {
            error = "Permiss\u00e3o de microfone negada; tom n\u00e3o alterado.";
        } catch (Exception e) {
            error = "Falha na detec\u00e7\u00e3o de tom; tom n\u00e3o alterado.";
        } finally {
            if (recorder != null) recorder.release();
        }
        final float[] captured = samples;
        final int rate = sampleRate;
        final String failure = error;
        final boolean cancelled = cancelDetect;
        runOnUiThread(() -> finishKeyDetection(captured, rate, failure, cancelled));
    }

    void finishKeyDetection(float[] samples, int sampleRate, String error, boolean cancelled) {
        detectingKey = false;
        if (detectKeyButton != null) {
            detectKeyButton.setEnabled(true);
            detectKeyButton.setText("Detectar tom");
        }
        String pausedNote = previewPausedForDetect ? " Preview pausado." : "";
        previewPausedForDetect = false;
        if (cancelled) {
            statusLabel.setText("Detec\u00e7\u00e3o de tom cancelada; tom n\u00e3o alterado." + pausedNote);
            return;
        }
        if (error != null || samples == null) {
            statusLabel.setText((error != null ? error
                    : "N\u00e3o ouvi nada utiliz\u00e1vel; tom n\u00e3o alterado.") + pausedNote);
            return;
        }
        KeyDetect.Result result;
        try {
            result = KeyDetect.estimate(samples, sampleRate);
        } catch (Exception e) {
            result = null;
        }
        if (result == null || !result.valid
                || result.root < 0 || result.root > 11
                || result.scaleIndex < 0 || result.scaleIndex > 6) {
            statusLabel.setText("N\u00e3o consegui identificar o tom (sil\u00eancio ou som confuso?); "
                    + "tom n\u00e3o alterado. Tente de novo mais perto do microfone." + pausedNote);
            return;
        }
        String[] rootNames = {"D\u00f3", "D\u00f3#", "R\u00e9", "R\u00e9#", "Mi", "F\u00e1",
                "F\u00e1#", "Sol", "Sol#", "L\u00e1", "L\u00e1#", "Si"};
        String[] scaleNames = {"maior", "menor natural", "menor harm\u00f4nica", "d\u00f3rico",
                "fr\u00edgio", "l\u00eddio", "mixol\u00eddio"};
        int pct = (int) Math.round(Math.max(0.0, Math.min(1.0, result.confidence)) * 100);
        String msg = "Tom detectado: " + rootNames[result.root] + " "
                + scaleNames[result.scaleIndex] + " (confian\u00e7a " + pct + "%)";
        if (result.confidence < 0.5) msg += " \u2014 confian\u00e7a baixa, confira de ouvido";
        if (!pausedNote.isEmpty()) msg += ". Preview pausado.";
        // Aplica nos combos e regenera pelo caminho live normal; o override
        // mantem a mensagem mesmo se o listener do spinner disparar depois.
        detectStatusOverride = msg;
        detectStatusUntilMs = System.currentTimeMillis() + 2000;
        rootSp.setSelection(result.root);
        scaleSp.setSelection(result.scaleIndex);
        regenerate();
        statusLabel.setText(msg);
    }

    void shareFile(String name, byte[] data, String mime) {
        try {
            File dir = new File(getCacheDir(), "shared");
            dir.mkdirs();
            File file = new File(dir, name);
            FileOutputStream fos = new FileOutputStream(file);
            fos.write(data); fos.close();
            Uri uri = Uri.parse("content://" + getPackageName() + ".files/" + name);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(mime);
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, "Compartilhar"));
        } catch (Exception e) {
            Toast.makeText(this, "Falha ao compartilhar: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ---- Preview sonoro (mesma sintese simples do plugin) ----
    void togglePlay() {
        if (playing) stopAudio();
        else startAudio();
    }
    void startAudio() {
        regenerate(); // com edicao manual, mantem o loop editado
        playing = true;
        playButton.setText("■ Parar"); if (editorPlayButton != null) editorPlayButton.setText("■ Parar");
        audioThread = new Thread(() -> renderLoop());
        audioThread.start();
    }
    void stopAudio() {
        playing = false;
        playButton.setText("▶ Tocar"); if (editorPlayButton != null) editorPlayButton.setText("▶ Tocar");
        if (audioTrack != null) {
            try { audioTrack.pause(); audioTrack.flush(); audioTrack.release(); }
            catch (Exception ignored) {}
            audioTrack = null;
        }
    }
    @Override protected void onPause() {
        super.onPause();
        if (playing) stopAudio();
        if (detectingKey) cancelDetect = true;
    }

    // Preview audivel de uma nota do editor, com FX/HYPER se ligados
    void playPreviewNote(int pitch, int channel, int velocity) {
        new Thread(() -> {
            int sr = 44100, total = sr * 7 / 10;
            short[] pcm = new short[total];
            double freq = 440.0 * Math.pow(2.0, (pitch - 69) / 12.0);
            java.util.Random noise = new java.util.Random(7);
            double[] string = null; int spos = 0;
            if (fxEnabled && channel != 9) {
                int len = Math.max(2, (int) (sr / freq));
                string = new double[len]; double prev = 0;
                for (int k = 0; k < len; k++) {
                    double wn = noise.nextFloat() * 2 - 1;
                    string[k] = 0.5 * (wn + prev); prev = wn;
                }
            }
            double hp = 0, pre = 0, post = 0, cab = 0, pres = 0, phase = 0;
            for (int i = 0; i < total; i++) {
                double env = velocity / 127.0 * Math.exp(-i / (sr * 0.35));
                double v;
                if (channel == 9) {
                    v = pitch == 36 ? Math.sin(2 * Math.PI * 55.0 * i / sr) * 0.8
                                    : (noise.nextFloat() * 2 - 1) * 0.35;
                    v *= env;
                } else if (string != null) {
                    int i0 = spos % string.length, i1 = (spos + 1) % string.length;
                    double cur = string[i0];
                    string[i0] = (channel == 2 ? 0.998 : 0.996) * 0.5 * (cur + string[i1]);
                    spos++;
                    v = cur * env * (channel == 2 ? 0.8 : 0.65);
                } else {
                    phase += 2 * Math.PI * freq / sr;
                    v = (Math.sin(phase) + 0.3 * Math.sin(2 * phase)) * env * 0.4;
                }
                if (hyperEnabled && fxEnabled && channel != 9) {
                    hp += 0.013 * (v - hp);
                    pre += 0.45 * ((v - hp) - pre);
                    double x = Math.tanh(Math.tanh(pre * 14.0) * 2.2);
                    post += 0.35 * (x - post); cab += 0.5 * (post - cab);
                    v = (cab + 0.3 * (cab - pres)) * 0.9;
                    pres += 0.08 * (cab - pres);
                }
                pcm[i] = (short) (Math.max(-0.95, Math.min(0.95, v)) * 32767);
            }
            try {
                AudioTrack track = new AudioTrack.Builder()
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setAudioFormat(new AudioFormat.Builder().setSampleRate(sr)
                                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                        .setBufferSizeInBytes(pcm.length * 2)
                        .setTransferMode(AudioTrack.MODE_STATIC).build();
                track.write(pcm, 0, pcm.length);
                track.play();
                Thread.sleep(800);
                track.release();
            } catch (Exception ignored) {}
        }).start();
    }
    void renderLoop() {
        Generator.Loop current = liveLoop;
        int sampleRate = 44100;

        int bufferSize = AudioTrack.getMinBufferSize(sampleRate,
                AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        audioTrack = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(Math.max(bufferSize, 8192))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        audioTrack.play();

        class Voice { int pitch, channel; double phase, env, freq; double[] string; int stringPos; }
        Voice[] voices = new Voice[64];
        for (int i = 0; i < voices.length; i++) voices[i] = new Voice();
        java.util.Random noise = new java.util.Random(42);
        short[] chunk = new short[1024];

        while (playing) {
            if (liveLoop != current) {
                for (Voice v : voices) v.env = 0;
            }
            current = liveLoop;  // alteracoes ao vivo entram no proximo loop
            double spt = 60.0 / current.params.bpm / Generator.PPQ;
            int total = (int) (current.totalTicks * spt * sampleRate);
            List<Generator.Note> notesNow = new ArrayList<>();
            for (Generator.Track t : current.tracks) notesNow.addAll(t.notes);
            Collections.sort(notesNow, (a, b) -> Integer.compare(a.start, b.start));
            int noteIdx = 0;
            for (int pos = 0; pos < total && playing; pos += chunk.length) {
                int count = Math.min(chunk.length, total - pos);
                for (int i = 0; i < count; i++) {
                    int samplePos = pos + i;
                    while (noteIdx < notesNow.size()
                            && (int) (notesNow.get(noteIdx).start * spt * sampleRate) <= samplePos) {
                        Generator.Note n = notesNow.get(noteIdx++);
                        for (Voice v : voices) {
                            if (v.env <= 0.001) {
                                v.pitch = n.pitch; v.channel = n.channel;
                                v.freq = 440.0 * Math.pow(2.0, (n.pitch - 69) / 12.0);
                                v.phase = 0; v.env = n.vel / 127.0;
                                if (fxEnabled && n.channel != 9) {
                                    // som criado do zero: corda fisica (Karplus-Strong)
                                    int len = Math.max(2, (int) (sampleRate / v.freq));
                                    v.string = new double[len];
                                    double prevN = 0;
                                    for (int k = 0; k < len; k++) {
                                        double wn = noise.nextFloat() * 2 - 1;
                                        v.string[k] = 0.5 * (wn + prevN); // excitacao filtrada: sem chiado
                                        prevN = wn;
                                    }
                                    v.stringPos = 0;
                                } else v.string = null;
                                break;
                            }
                        }
                    }
                    double sample = 0;
                    double drumSample = 0;
                    for (Voice v : voices) {
                        if (v.env <= 0.001) continue;
                        double decay = v.channel == 9 ? 0.9993 : (v.channel == 2 ? 0.99995 : 0.99985);
                        v.env *= decay;
                        if (v.channel == 9) {
                            if (v.pitch == 36) {
                                v.phase += 2 * Math.PI * 55.0 / sampleRate;
                                drumSample += Math.sin(v.phase) * v.env * 0.55;
                            } else {
                                drumSample += (noise.nextFloat() * 2 - 1) * v.env * 0.13;
                            }
                        } else if (v.channel == 2) {
                            v.phase += 2 * Math.PI * v.freq / sampleRate;
                            double bass = (Math.sin(v.phase) + 0.4 * Math.sin(2 * v.phase)) * v.env * 0.55;
                            if (fxEnabled && v.string != null) {
                                int i0 = v.stringPos % v.string.length;
                                int i1 = (v.stringPos + 1) % v.string.length;
                                double cur = v.string[i0];
                                v.string[i0] = 0.998 * 0.5 * (cur + v.string[i1]);
                                v.stringPos++;
                                bass = cur * v.env * 0.65;
                            }
                            sample += bass;
                        } else {
                            v.phase += 2 * Math.PI * v.freq / sampleRate;
                            double tone = (Math.sin(v.phase) + 0.3 * Math.sin(2 * v.phase)
                                    + 0.12 * Math.sin(3 * v.phase)) * v.env * 0.22;
                            if (fxEnabled && v.string != null) {
                                int i0 = v.stringPos % v.string.length;
                                int i1 = (v.stringPos + 1) % v.string.length;
                                double cur = v.string[i0];
                                v.string[i0] = 0.996 * 0.5 * (cur + v.string[i1]);
                                v.stringPos++;
                                tone = cur * v.env * 0.5;
                            }
                            sample += tone;
                        }
                    }
                    double dry = sample;
                    if (hyperEnabled && fxEnabled) {
                        // amp de verdade sobre a corda: HP -> LP pre -> drive
                        // assimetrico -> LP pos (corta o chiado, sobra o sustain)
                        ampHp += 0.013 * (dry - ampHp);
                        double x = dry - ampHp;
                        ampPre += 0.45 * (x - ampPre);
                        x = Math.tanh(ampPre * 14.0);   // estagio 1: preamp
                        x = Math.tanh(x * 2.2);          // estagio 2: power amp
                        ampPost += 0.35 * (x - ampPost); // caixa (cab)
                        ampCab += 0.5 * (ampPost - ampCab);
                        dry = (ampCab + 0.3 * (ampCab - ampPres)) * 0.95;
                        ampPres += 0.08 * (ampCab - ampPres);
                    }
                    // Bateria fora do amp, ganho compensado igual ao plugin
                    double drumGain = 1.0, melTrim = 1.0;
                    if (fxEnabled && hyperEnabled) { drumGain = 3.6; melTrim = 0.45; }
                    else if (fxEnabled)           { drumGain = 2.9; melTrim = 0.85; }
                    sample = Math.tanh((dry * melTrim + drumSample * drumGain) * 1.15) * 0.92;
                    chunk[i] = (short) (sample * 32767);
                }
                if (audioTrack != null) audioTrack.write(chunk, 0, count);
                final float fraction = total > 0 ? (float) pos / total : 0f;
                runOnUiThread(() -> {
                    if (progressBar != null) progressBar.setProgress((int) (fraction * 1000));
                    if (pianoRoll != null) pianoRoll.setPlayhead(fraction);
                    if (midiEditor != null) midiEditor.setPlayhead(fraction);
                });
            }
        }
    }

    byte[] renderMp3(Generator.Loop current) { return renderMp3(current, -1); }
    byte[] renderMp3(Generator.Loop current, int layer) {
        int sr = 44100;
        double spt = 60.0 / current.params.bpm / Generator.PPQ;
        int total = (int) (current.totalTicks * spt * sr) + sr / 2;
        double[] mix = new double[total];
        java.util.Random noise = new java.util.Random(42);
        for (Generator.Track t : current.tracks) {
            if (layer >= 0 && t.layer != layer) continue;
            for (Generator.Note n : t.notes) {
                int start = (int) (n.start * spt * sr);
                int len = Math.max(1024, (int) (n.dur * spt * sr));
                double freq = 440.0 * Math.pow(2.0, (n.pitch - 69) / 12.0);
                double env = n.vel / 127.0;
                for (int i = 0; i < len && start + i < total; i++) {
                    double decay = Math.exp(-i / (sr * (n.channel == 9 ? 0.08 : 0.9)));
                    double v;
                    if (n.channel == 9) {
                        v = n.pitch == 36
                            ? Math.sin(2 * Math.PI * 55.0 * i / sr) * 0.55
                            : (noise.nextFloat() * 2 - 1) * 0.13;
                    } else if (n.channel == 2) {
                        double ph = 2 * Math.PI * freq * i / sr;
                        v = (Math.sin(ph) + 0.4 * Math.sin(2 * ph)) * 0.5;
                    } else {
                        double ph = 2 * Math.PI * freq * i / sr;
                        v = (Math.sin(ph) + 0.3 * Math.sin(2 * ph)) * 0.2;
                    }
                    mix[start + i] += v * env * decay;
                }
            }
        }
        short[] pcm = new short[total];
        for (int i = 0; i < total; i++)
            pcm[i] = (short) (Math.tanh(mix[i] * 1.15) * 0.92 * 32767);
        return ShineMp3.encode(pcm, sr, 128);
    }
    void writeIntLE(java.io.ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF); o.write((v >> 8) & 0xFF);
        o.write((v >> 16) & 0xFF); o.write((v >> 24) & 0xFF);
    }
    void writeShortLE(java.io.ByteArrayOutputStream o, int v) {
        o.write(v & 0xFF); o.write((v >> 8) & 0xFF);
    }
}
