package com.backgroundjd.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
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

/** Background JD Android: mesmas funcoes do plugin VST3. */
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
    Button playButton;
    volatile boolean playing = false;
    Thread audioThread;
    AudioTrack audioTrack;
    SecureRandom secureRandom = new SecureRandom();

    Spinner modeSp, drumsSp, bassSp, chordsSp, melodySp, rootSp, scaleSp, meterSp, presetSp;
    int variation = 1; // 0=A 1=B(base) 2=C 3=D, mesma seed
    Button[] variationButtons = new Button[4];
    boolean applyingPreset = false;
    Spinner bassOctSp, chordOctSp, melodyOctSp;
    SeekBar complexityBar, boostBar, humanizeBar, bpmBar;
    TextView bpmLabel;
    CheckBox[] layerChecks = new CheckBox[4];
    CheckBox lockCheck;
    CheckBox fxCheck;
    volatile boolean fxEnabled;
    volatile boolean hyperEnabled;
    double ampHp, ampPre, ampPost, ampCab, ampPres;
    BladeSwitchView hyperSwitchRef;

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
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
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

        root.addView(label("Background JD", 30, TEXT, true));
        seedLabel = label("", 12, MUTED, false);
        root.addView(seedLabel);

        LinearLayout buttons = row(root);
        Button generate = button("GERAR NOVO", true);
        generate.setOnClickListener(v -> {
            if (!seedLocked) params.seed = secureRandom.nextLong();
            regenerate();
        });
        buttons.addView(generate);
        playButton = button("▶ Tocar", false);
        playButton.setOnClickListener(v -> togglePlay());
        buttons.addView(playButton);

        LinearLayout buttons2 = row(root);
        Button apply = button("Aplicar na mesma seed", false);
        apply.setOnClickListener(v -> regenerate());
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
            vb.setOnClickListener(v -> { variation = vi; refreshVariation(); regenerate(); });
            variationButtons[i] = vb;
            varRow.addView(vb);
        }
        varCol.addView(varRow);
        presetRow.addView(varCol);

        LinearLayout r1 = row(root);
        modeSp = spinner(r1, "Modo", new String[]{"Backing (so a base)", "Full (com guitarra)"}, 0);
        drumsSp = spinner(r1, "Bateria", new String[]{"Trap", "Rock", "MathRock"}, 0);
        bassSp = spinner(r1, "Baixo", new String[]{"808 trap", "Sustentado", "Groove"}, 0);
        LinearLayout r2 = row(root);
        chordsSp = spinner(r2, "Acordes", new String[]{"Arpejo", "Sustentado", "Stabs"}, 0);
        melodySp = spinner(r2, "Melodia", new String[]{"Espacada", "Tapping", "Desligada"}, 0);
        rootSp = spinner(r2, "Tom", new String[]{"Do","Do#","Re","Re#","Mi","Fa","Fa#","Sol","Sol#","La","La#","Si"}, 4);
        LinearLayout r3 = row(root);
        scaleSp = spinner(r3, "Escala", new String[]{"Maior","Menor natural","Menor harmonica","Dorico","Frigio","Lidio","Mixolidio"}, 1);
        meterSp = spinner(r3, "Compasso", new String[]{"4/4","7/8","5/4","6/8","3/4"}, 0);
        LinearLayout knobRow1 = row(root);
        bassOctKnob = new KnobView(this, "OIT. BAIXO", -2, 1, -1);
        chordOctKnob = new KnobView(this, "OIT. ACORDES", -2, 1, -1);
        melodyOctKnob = new KnobView(this, "OIT. MELODIA", -2, 1, -1);
        for (KnobView k : new KnobView[]{bassOctKnob, chordOctKnob, melodyOctKnob})
            knobRow1.addView(k, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout knobRow2 = row(root);
        complexityKnob = new KnobView(this, "COMPLEXIDADE", 0, 100, 35);
        boostKnob = new KnobView(this, "BASS BOOST", 0, 100, 100);
        humanizeKnob = new KnobView(this, "HUMANIZACAO", 0, 100, 15);
        for (KnobView k : new KnobView[]{complexityKnob, boostKnob, humanizeKnob})
            knobRow2.addView(k, new LinearLayout.LayoutParams(0,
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

        LinearLayout exports = row(root);
        Button midiBtn = button("Compartilhar MIDI", false);
        midiBtn.setOnClickListener(v -> shareFile("background-jd.mid",
                Generator.midiBytes(loop), "audio/midi"));
        exports.addView(midiBtn);
        Button wavBtn = button("Compartilhar MP3", false);
        wavBtn.setOnClickListener(v -> shareFile("background-jd.mp3",
                renderMp3(loop), "audio/mpeg"));
        exports.addView(wavBtn);

        String[] layerNames2 = {"Melodia", "Acordes", "Baixo", "Bateria"};
        String[] layerFiles = {"melodia", "acordes", "baixo", "bateria"};
        root.addView(label("MIDI por camada", 12, MUTED, false));
        LinearLayout midiRow = row(root);
        for (int i = 0; i < 4; i++) {
            final int li = i;
            Button b = button(layerNames2[i], false);
            b.setTextSize(12);
            b.setOnClickListener(v -> shareFile("background-jd-" + layerFiles[li] + ".mid",
                    Generator.midiBytes(loop, li), "audio/midi"));
            midiRow.addView(b);
        }
        root.addView(label("Stems MP3", 12, MUTED, false));
        LinearLayout stemRow = row(root);
        for (int i = 0; i < 4; i++) {
            final int li = i;
            Button b = button(layerNames2[i], false);
            b.setTextSize(12);
            b.setOnClickListener(v -> shareFile("background-jd-" + layerFiles[li] + ".mp3",
                    renderMp3(loop, li), "audio/mpeg"));
            stemRow.addView(b);
        }

        statusLabel = label("", 12, MUTED, false);
        root.addView(statusLabel);
        pianoRoll = new PianoRollView(this);
        root.addView(pianoRoll);
        progressBar = new SeekBar(this);
        progressBar.setMax(1000);
        progressBar.setEnabled(false);
        root.addView(progressBar);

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
        regenerate();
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

    void regenerate() {
        if (modeSp != null) readParams();
        loop = Generator.generate(params);
        liveLoop = loop;
        seedLabel.setText("Seed: " + params.seed + "  (cada GERAR NOVO sorteia outra)");
        if (pianoRoll != null) pianoRoll.setLoop(loop);
        int notes = 0;
        for (Generator.Track t : loop.tracks) notes += t.notes.size();
        statusLabel.setText("Loop gerado: " + notes + " notas, " + params.bpm + " BPM.");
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
        regenerate();
        playing = true;
        playButton.setText("■ Parar");
        audioThread = new Thread(() -> renderLoop());
        audioThread.start();
    }
    void stopAudio() {
        playing = false;
        playButton.setText("▶ Tocar");
        if (audioTrack != null) {
            try { audioTrack.pause(); audioTrack.flush(); audioTrack.release(); }
            catch (Exception ignored) {}
            audioTrack = null;
        }
    }
    @Override protected void onPause() {
        super.onPause();
        if (playing) stopAudio();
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
        double[] delayBuf = new double[sampleRate];
        double[] verbBuf = new double[sampleRate / 2];
        int[] fxPos = {0};
        short[] chunk = new short[1024];

        while (playing) {
            if (liveLoop != current) {
                java.util.Arrays.fill(delayBuf, 0);
                java.util.Arrays.fill(verbBuf, 0);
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
                    int delayLen = (int) (sampleRate * 60.0 / current.params.bpm * 0.75);
                    double delayed = delayBuf[(fxPos[0] - delayLen + delayBuf.length) % delayBuf.length];
                    double verb = verbBuf[(fxPos[0] - 6615 + verbBuf.length) % verbBuf.length];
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
                    double wet = dry + delayed * 0.32 + verb * 0.22;
                    delayBuf[fxPos[0] % delayBuf.length] = dry + delayed * 0.38;
                    verbBuf[fxPos[0] % verbBuf.length] = dry * 0.6 + verb * 0.55;
                    fxPos[0]++;
                    sample = Math.tanh((wet + drumSample) * 1.15) * 0.92;
                    chunk[i] = (short) (sample * 32767);
                }
                if (audioTrack != null) audioTrack.write(chunk, 0, count);
                final float fraction = total > 0 ? (float) pos / total : 0f;
                runOnUiThread(() -> {
                    if (progressBar != null) progressBar.setProgress((int) (fraction * 1000));
                    if (pianoRoll != null) pianoRoll.setPlayhead(fraction);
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
        // delay pontuado + reverb (so no bus melodico simplificado)
        int delayLen = (int) (sr * 60.0 / current.params.bpm * 0.75);
        for (int i = delayLen; layer != 3 && i < total; i++)
            mix[i] += mix[i - delayLen] * 0.18;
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
