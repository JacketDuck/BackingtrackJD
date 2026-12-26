#include "PluginProcessor.h"
#include "PluginEditor.h"
extern "C" {
#include "layer3.h"
}
#include <cmath>

using namespace backgroundjd;

namespace {
juce::StringArray scaleNames() { return {"Maior","Menor natural","Menor harmonica","Dorico","Frigio","Lidio","Mixolidio"}; }
juce::StringArray noteNames() { return {"Do","Do#","Re","Re#","Mi","Fa","Fa#","Sol","Sol#","La","La#","Si"}; }
}

BackgroundJDProcessor::BackgroundJDProcessor()
    : AudioProcessor(BusesProperties()
                         .withInput("Input", juce::AudioChannelSet::stereo(), true)
                         .withOutput("Output", juce::AudioChannelSet::stereo(), true)),
      apvts(*this, nullptr, "PARAMS", createLayout())
{
    // Entrada de audio existe so p/ a deteccao de tom; nunca e passada
    // pra saida (sem feedback). Buffer ja nasce alocado p/ o caso de a
    // captura comecar antes de prepareToPlay com o sample rate final.
    captureBuffer_.assign((size_t)(48000.0 * (kCaptureSeconds + 0.5)), 0.0f);
    std::random_device rd;
    seed_.store((std::uint64_t(rd()) << 32) ^ rd());
    rebuildLoop();
    for (auto* param : getParameters())
        if (auto* ranged = dynamic_cast<juce::RangedAudioParameter*>(param))
            apvts.addParameterListener(ranged->getParameterID(), this);
}

juce::AudioProcessorValueTreeState::ParameterLayout BackgroundJDProcessor::createLayout()
{
    std::vector<std::unique_ptr<juce::RangedAudioParameter>> params;
    auto addChoice = [&](const char* id, const char* name, juce::StringArray choices, int def) {
        params.push_back(std::make_unique<juce::AudioParameterChoice>(id, name, choices, def));
    };
    addChoice("preset", "Preset", {"Personalizado", juce::String::fromUTF8("Trap melanc\xc3\xb3" "lico"),
        "Math rock limpo", "Hyper pesado", juce::String::fromUTF8("Lo-fi espa\xc3\xa7" "ado")}, 0);
    addChoice("mode", "Modo", {juce::String::fromUTF8("Backing (s\xc3\xb3 a base)"), "Full (com guitarra)"}, 0);
    // Indices 0-2 antigos intactos; 3-6 novos grooves (estado salvo guarda
    // o indice desnormalizado, entao projetos antigos nao mudam de estilo).
    addChoice("drums", "Bateria",
              {"Trap", "Rock", "MathRock", "Bossa math", "Funk", "Drill", "Lo-fi"}, 0);
    addChoice("bass", "Baixo", {"808 trap", "Sustentado", "Groove"}, 0);
    addChoice("chords", "Acordes", {"Arpejo", "Sustentado", "Stabs"}, 0);
    addChoice("melody", "Melodia", {juce::String::fromUTF8("Espa\xc3\xa7" "ada"), "Tapping", "Desligada"}, 0);
    addChoice("root", "Tom", noteNames(), 4);            // Mi
    addChoice("scale", "Escala", scaleNames(), 1);       // menor natural
    addChoice("meter", "Compasso", {"4/4", "7/8", "5/4", "6/8", "3/4"}, 0);
    params.push_back(std::make_unique<juce::AudioParameterFloat>(
        "bpm", "BPM", 80.0f, 200.0f, 152.0f));
    params.push_back(std::make_unique<juce::AudioParameterFloat>(
        "complexity", "Complexidade", 0.0f, 1.0f, 0.35f));
    params.push_back(std::make_unique<juce::AudioParameterFloat>(
        "bassBoost", "Bass boost", 0.0f, 1.0f, 1.0f));
    params.push_back(std::make_unique<juce::AudioParameterFloat>(
        "humanize", juce::String::fromUTF8("Humaniza\xc3\xa7\xc3\xa3o"), 0.0f, 1.0f, 0.15f));
    addChoice("bassOctave", "Oitava do baixo", {"-2", "-1", "0", "+1"}, 1);
    addChoice("chordOctave", "Oitava dos acordes", {"-2", "-1", "0", "+1"}, 1);
    addChoice("melodyOctave", "Oitava da melodia", {"-2", "-1", "0", "+1"}, 1);
    params.push_back(std::make_unique<juce::AudioParameterBool>("layerMelody", "Camada melodia", true));
    params.push_back(std::make_unique<juce::AudioParameterBool>("layerChords", "Camada acordes", true));
    params.push_back(std::make_unique<juce::AudioParameterBool>("layerBass", "Camada baixo", true));
    params.push_back(std::make_unique<juce::AudioParameterBool>("layerDrums", "Camada bateria", true));
    params.push_back(std::make_unique<juce::AudioParameterBool>("preview", "Preview sonoro", true));
    return {params.begin(), params.end()};
}

Parameters BackgroundJDProcessor::readParameters() const
{
    Parameters p;
    auto get = [&](const char* id) { return apvts.getRawParameterValue(id)->load(); };
    p.seed = seed_.load();
    p.mode = get("mode") > 0.5f ? Mode::Full : Mode::Backing;
    p.drumStyle = (DrumStyle)(int)get("drums");
    p.bassStyle = (BassStyle)(int)get("bass");
    p.chordStyle = (ChordStyle)(int)get("chords");
    p.melodyStyle = (MelodyStyle)(int)get("melody");
    p.rootNote = (int)get("root");
    p.scale = (Scale)(int)get("scale");
    static const int meters[5][2] = {{4,4},{7,8},{5,4},{6,8},{3,4}};
    int m = (int)get("meter");
    p.beatsPerBar = meters[m][0];
    p.beatUnit = meters[m][1];
    static const double varOffset[4] = {-0.20, 0.0, 0.18, 0.35};
    p.complexity = juce::jlimit(0.0, 1.0, (double)get("complexity") + varOffset[juce::jlimit(0, 3, variation_.load())]);
    p.bassBoost = get("bassBoost");
    p.humanize = get("humanize");
    p.bassOctave = (int)get("bassOctave") - 2;
    p.chordOctave = (int)get("chordOctave") - 2;
    p.melodyOctave = (int)get("melodyOctave") - 2;
    p.layers[0] = get("layerMelody") > 0.5f;
    p.layers[1] = get("layerChords") > 0.5f;
    p.layers[2] = get("layerBass") > 0.5f;
    p.layers[3] = get("layerDrums") > 0.5f;
    p.bpm = (int)get("bpm");
    return p;
}

void BackgroundJDProcessor::rebuildLoop()
{
    auto p = readParameters();
    auto loop = generate(p);
    std::lock_guard<std::mutex> lock(loopMutex_);
    loop_ = std::move(loop);
    lastParams_ = p;
    edited_.store(false);  // gerar volta ao gerado, descarta edicao manual
}

void BackgroundJDProcessor::applyEditedLoop(const Loop& loop)
{
    std::lock_guard<std::mutex> lock(loopMutex_);
    loop_ = loop;
    edited_.store(true);
}

void BackgroundJDProcessor::generateNew()
{
    if (!seedLocked_.load()) {
        std::random_device rd;
        seed_.store((std::uint64_t(rd()) << 32) ^ rd());
    }
    rebuildLoop();
}

void BackgroundJDProcessor::regenerateSameSeed() { rebuildLoop(); }

Loop BackgroundJDProcessor::currentLoop() const
{
    std::lock_guard<std::mutex> lock(loopMutex_);
    return loop_;
}

Parameters BackgroundJDProcessor::currentParameters() const
{
    std::lock_guard<std::mutex> lock(loopMutex_);
    return lastParams_;
}

juce::String BackgroundJDProcessor::exportMidiToFile(const juce::File& file, int layer)
{
    auto loop = currentLoop();
    auto bytes = midiBytes(loop, layer);
    if (file.replaceWithData(bytes.data(), bytes.size()))
        return "MIDI exportado: " + file.getFullPathName();
    return "Falha ao exportar MIDI.";
}


bool BackgroundJDProcessor::isBusesLayoutSupported(const BusesLayout& layouts) const
{
    const auto out = layouts.getMainOutputChannelSet();
    const auto in = layouts.getMainInputChannelSet();
    const bool outOk = out == juce::AudioChannelSet::stereo()
                    || out == juce::AudioChannelSet::mono();
    // Entrada pode vir desligada/mono/estereo conforme a DAW; a deteccao
    // de tom trata "sem entrada" como silencio (status no editor).
    const bool inOk = in.isDisabled()
                   || in == juce::AudioChannelSet::stereo()
                   || in == juce::AudioChannelSet::mono();
    return outOk && inOk;
}

void BackgroundJDProcessor::prepareToPlay(double sampleRate, int)
{
    sampleRate_ = sampleRate;
    voices_.assign(64, Voice{});
    loopPositionTicks_ = 0.0;
    captureActive_.store(false);
    captureBuffer_.assign((size_t)(sampleRate * (kCaptureSeconds + 0.5)), 0.0f);
}

void BackgroundJDProcessor::startKeyCapture()
{
    const int target = juce::jmin((int)captureBuffer_.size(),
                                  (int)(sampleRate_ * kCaptureSeconds));
    capturePos_.store(0);
    capturePeak_.store(0.0f);
    captureTarget_.store(target);
    captureFinished_.store(false);
    captureActive_.store(true);   // por ultimo: audio so copia com tudo pronto
}

std::vector<float> BackgroundJDProcessor::capturedSamples() const
{
    const int n = juce::jlimit(0, (int)captureBuffer_.size(), capturePos_.load());
    return std::vector<float>(captureBuffer_.begin(), captureBuffer_.begin() + n);
}

juce::File BackgroundJDProcessor::writeTempMidiFile()
{
    auto file = juce::File::getSpecialLocation(juce::File::tempDirectory)
                    .getChildFile("JDBacking-" + juce::String((juce::int64)seed()) + ".mid");
    auto bytes = midiBytes(currentLoop());
    file.replaceWithData(bytes.data(), bytes.size());
    return file;
}

void BackgroundJDProcessor::processBlock(juce::AudioBuffer<float>& buffer, juce::MidiBuffer& midi)
{
    juce::ScopedNoDenormals noDenormals;
    const int numSamples = buffer.getNumSamples();
    auto output = getBusBuffer(buffer, false, 0);

    // Deteccao de tom: copia a entrada (mix mono) pro buffer pre-alocado
    // ANTES de limpar a saida. A entrada nunca vai pra saida (feedback) e,
    // durante a escuta, o plugin fica mudo e nao emite MIDI, pra nao
    // ouvir a si mesmo caso a DAW roteie a saida de volta pra entrada.
    if (captureActive_.load()) {
        auto input = getBusBuffer(buffer, true, 0);
        const int inChannels = input.getNumChannels();
        int pos = capturePos_.load();
        const int target = captureTarget_.load();
        float peak = capturePeak_.load();
        const int room = juce::jmax(0, target - pos);
        const int toCopy = juce::jmin(numSamples, room);
        for (int i = 0; i < toCopy; ++i) {
            float s = 0.0f;
            for (int ch = 0; ch < inChannels; ++ch)
                s += input.getReadPointer(ch)[i];
            if (inChannels > 0) s /= (float)inChannels;
            captureBuffer_[(size_t)(pos + i)] = s;
            peak = juce::jmax(peak, std::abs(s));
        }
        pos += toCopy;
        capturePeak_.store(peak);
        capturePos_.store(pos);
        if (pos >= target) {
            captureActive_.store(false);
            captureFinished_.store(true);
        }
        output.clear();
        return;
    }
    output.clear();

    double bpm = 152.0;
    double ppqPosition = -1.0;
    bool playing = false;
    if (auto* ph = getPlayHead()) {
        if (auto pos = ph->getPosition()) {
            if (pos->getBpm()) bpm = *pos->getBpm();
            if (pos->getPpqPosition()) ppqPosition = *pos->getPpqPosition();
            playing = pos->getIsPlaying();
        }
    }
    const bool internal = internalPlaying_.load();
    const bool notePreview = previewNote_.load() != 0;
    if (!playing && !internal && !notePreview) { wasPlaying_ = false; playheadFraction_.store(0.0); return; }
    if (!playing)
        bpm = apvts.getRawParameterValue("bpm")->load();

    Loop loop;
    Parameters params;
    {
        std::lock_guard<std::mutex> lock(loopMutex_);
        loop = loop_;
        params = lastParams_;
    }
    const int barTicks = kPpq * 4 * params.beatsPerBar / params.beatUnit;
    const int loopTicks = barTicks * params.bars;
    const double ticksPerSample = (bpm / 60.0) * kPpq / sampleRate_;

    double startTick;
    if (playing && ppqPosition >= 0.0) {
        startTick = std::fmod(ppqPosition * kPpq, (double)loopTicks);
        if (startTick < 0) startTick += loopTicks;
    } else {
        startTick = loopPositionTicks_;
    }
    loopPositionTicks_ = std::fmod(startTick + ticksPerSample * numSamples, (double)loopTicks);
    playheadFraction_.store(loopTicks > 0 ? startTick / (double)loopTicks : 0.0);

    const bool preview = apvts.getRawParameterValue("preview")->load() > 0.5f;
    auto* left = output.getWritePointer(0);
    auto* right = output.getNumChannels() > 1 ? output.getWritePointer(1) : left;

    // Agenda notas que comecam neste bloco (com volta do loop)
    struct Hit { int sample; const Note* note; };
    std::vector<Hit> hits;
    double endTick = startTick + ticksPerSample * numSamples;
    for (auto& track : loop.tracks) {
        if (!playing && !internal) break;
        for (auto& n : track.notes) {
            for (double base : {0.0, (double)loopTicks}) {
                double t = n.startTick + base;
                if (t >= startTick && t < endTick) {
                    int sample = (int)((t - startTick) / ticksPerSample);
                    hits.push_back({juce::jlimit(0, numSamples - 1, sample), &n});
                    midi.addEvent(juce::MidiMessage::noteOn(n.channel + 1, n.pitch,
                                                            (juce::uint8)n.velocity), sample);
                    int offSample = sample + (int)(n.durationTicks / ticksPerSample);
                    if (offSample < numSamples)
                        midi.addEvent(juce::MidiMessage::noteOff(n.channel + 1, n.pitch), offSample);
                }
            }
        }
    }

    if (!preview && !notePreview) return;
    if (int packed = previewNote_.exchange(0)) {
        int v = packed - 1;
        Note pn; pn.pitch = v % 128; pn.channel = (v / 128) % 128; pn.velocity = v / 16384;
        for (auto& voice : voices_) if (voice.env <= 0.001) {
            voice.pitch = pn.pitch; voice.channel = pn.channel;
            voice.freq = 440.0 * std::pow(2.0, (pn.pitch - 69) / 12.0);
            voice.phase = 0.0; voice.env = pn.velocity / 127.0;
            voice.string.clear(); voice.stringPos = 0;
            if (fx_.load() && pn.channel != 9) {
                int len = juce::jmax(2, (int)(sampleRate_ / voice.freq));
                voice.string.resize((size_t)len);
                double prevN = 0;
                for (int k = 0; k < len; ++k) {
                    double wn = noiseRng_.nextFloat() * 2.0 - 1.0;
                    voice.string[(size_t)k] = 0.5 * (wn + prevN); prevN = wn;
                }
            }
            break;
        }
    }
    size_t hitIdx = 0;
    std::sort(hits.begin(), hits.end(), [](const Hit& a, const Hit& b) { return a.sample < b.sample; });
    for (int i = 0; i < numSamples; ++i) {
        while (hitIdx < hits.size() && hits[hitIdx].sample == i) {
            const Note& n = *hits[hitIdx].note;
            for (auto& v : voices_) {
                if (v.env <= 0.001) {
                    v.pitch = n.pitch;
                    v.channel = n.channel;
                    v.freq = 440.0 * std::pow(2.0, (n.pitch - 69) / 12.0);
                    v.phase = 0.0;
                    v.env = n.velocity / 127.0;
                    v.string.clear(); v.stringPos = 0;
                    if (fx_.load() && n.channel != 9) {
                        // som criado do zero: corda fisica (Karplus-Strong),
                        // excitacao filtrada para nao virar chiado
                        int len = juce::jmax(2, (int)(sampleRate_ / v.freq));
                        v.string.resize((size_t)len);
                        double prevN = 0;
                        for (int k = 0; k < len; ++k) {
                            double wn = noiseRng_.nextFloat() * 2.0 - 1.0;
                            v.string[(size_t)k] = 0.5 * (wn + prevN);
                            prevN = wn;
                        }
                    }
                    break;
                }
            }
            ++hitIdx;
        }
        float sample = 0.0f;
        float drumSample = 0.0f;
        for (auto& v : voices_) {
            if (v.env <= 0.001) continue;
            double decay = v.channel == 9 ? 0.9993 : (v.channel == 2 ? 0.99995 : 0.99985);
            v.env *= decay;
            if (v.channel == 9) {
                // bateria: ruido filtrado pelo envelope; bumbo = seno grave
                if (v.pitch == 36) {
                    v.phase += 2.0 * juce::MathConstants<double>::pi * 55.0 / sampleRate_;
                    drumSample += (float)(std::sin(v.phase) * v.env * 0.9);
                } else {
                    drumSample += (noiseRng_.nextFloat() * 2.0f - 1.0f) * (float)v.env * 0.25f;
                }
            } else if (!v.string.empty()) {
                size_t i0 = v.stringPos % v.string.size();
                size_t i1 = (v.stringPos + 1) % v.string.size();
                double cur = v.string[i0];
                double damp = v.channel == 2 ? 0.998 : 0.996;
                v.string[i0] = damp * 0.5 * (cur + v.string[i1]);
                ++v.stringPos;
                sample += (float)(cur * v.env * (v.channel == 2 ? 0.65 : 0.5));
            } else if (v.channel == 2) {
                // 808: fundamental + harmonico audivel em alto-falante pequeno
                v.phase += 2.0 * juce::MathConstants<double>::pi * v.freq / sampleRate_;
                sample += (float)((std::sin(v.phase) + 0.4 * std::sin(2.0 * v.phase)) * v.env * 0.55);
            } else {
                // guitarra limpa simples: fundamental + harmonicos suaves
                v.phase += 2.0 * juce::MathConstants<double>::pi * v.freq / sampleRate_;
                sample += (float)((std::sin(v.phase) + 0.3 * std::sin(2.0 * v.phase)
                                   + 0.12 * std::sin(3.0 * v.phase)) * v.env * 0.22);
            }
        }
        float out = sample;
        if (fx_.load() && hyper_.load()) {
            // amp sobre a corda: HP -> LP pre -> drive assimetrico -> LP pos
            ampHp_ += 0.013 * (out - ampHp_);
            double x = out - ampHp_;
            ampPre_ += 0.45 * (x - ampPre_);
            x = std::tanh(ampPre_ * 14.0);   // estagio 1: preamp
            x = std::tanh(x * 2.2);          // estagio 2: power amp
            ampPost_ += 0.35 * (x - ampPost_); // caixa (cab)
            ampCab_ += 0.5 * (ampPost_ - ampCab_);
            out = (float)((ampCab_ + 0.3 * (ampCab_ - ampPres_)) * 0.95);
            ampPres_ += 0.08 * (ampCab_ - ampPres_);
        }
        // Bateria fora do amp, com ganho compensado: corda/amp sobem o
        // melodico, entao bateria sobe junto e melodico recua um pouco.
        float drumGain = 1.0f, melTrim = 1.0f;
        if (fx_.load() && hyper_.load()) { drumGain = 2.2f; melTrim = 0.45f; }
        else if (fx_.load())             { drumGain = 1.8f; melTrim = 0.85f; }
        out = std::tanh((out * melTrim + drumSample * drumGain) * 1.15f) * 0.92f;
        left[i] = right[i] = juce::jlimit(-0.95f, 0.95f, out);
    }
}

juce::AudioProcessorEditor* BackgroundJDProcessor::createEditor()
{
    return new BackgroundJDEditor(*this);
}

void BackgroundJDProcessor::getStateInformation(juce::MemoryBlock& destData)
{
    auto state = apvts.copyState();
    state.setProperty("seed", (juce::int64)seed_.load(), nullptr);
    state.setProperty("seedLocked", seedLocked_.load(), nullptr);
    state.setProperty("variation", variation_.load(), nullptr);
    state.setProperty("fx", fx_.load(), nullptr);
    state.setProperty("hyper", hyper_.load(), nullptr);
    state.setProperty("edited", edited_.load(), nullptr);
    if (edited_.load()) {
        // notas editadas: camada,inicio,duracao,pitch,velocity,canal,bend por linha
        juce::String notes;
        auto loop = currentLoop();
        for (auto& t : loop.tracks)
            for (auto& n : t.notes)
                notes += juce::String((int)t.layer) + "," + juce::String(n.startTick) + ","
                       + juce::String(n.durationTicks) + "," + juce::String(n.pitch) + ","
                       + juce::String(n.velocity) + "," + juce::String(n.channel) + ","
                       + juce::String(n.bendSemitones) + "\n";
        state.setProperty("editedNotes", notes, nullptr);
        state.setProperty("editedTotalTicks", loop.totalTicks, nullptr);
    }
    juce::MemoryOutputStream stream(destData, true);
    state.writeToStream(stream);
}

void BackgroundJDProcessor::setStateInformation(const void* data, int sizeInBytes)
{
    juce::MemoryInputStream stream(data, (size_t)sizeInBytes, false);
    auto state = juce::ValueTree::readFromStream(stream);
    if (state.isValid()) {
        apvts.replaceState(state);
        seed_.store((std::uint64_t)(juce::int64)state.getProperty("seed", 0));
        seedLocked_.store((bool)state.getProperty("seedLocked", false));
        variation_.store((int)state.getProperty("variation", 1));
        fx_.store((bool)state.getProperty("fx", false));
        hyper_.store(fx_.load() && (bool)state.getProperty("hyper", false));
        rebuildLoop();
        if ((bool)state.getProperty("edited", false)) {
            Loop loop = currentLoop();
            for (auto& t : loop.tracks) t.notes.clear();
            auto lines = juce::StringArray::fromLines(state.getProperty("editedNotes", "").toString());
            static const char* names[4] = {"Melodia", "Acordes", "Baixo", "Bateria"};
            for (auto& line : lines) {
                auto f = juce::StringArray::fromTokens(line, ",", "");
                if (f.size() != 7) continue;
                int layer = juce::jlimit(0, 3, f[0].getIntValue());
                Track* track = nullptr;
                for (auto& t : loop.tracks) if ((int)t.layer == layer) track = &t;
                if (track == nullptr) {
                    Track t; t.name = names[layer]; t.layer = (Layer)layer;
                    loop.tracks.push_back(std::move(t));
                    track = &loop.tracks.back();
                }
                Note n;
                n.startTick = f[1].getIntValue(); n.durationTicks = f[2].getIntValue();
                n.pitch = f[3].getIntValue(); n.velocity = f[4].getIntValue();
                n.channel = f[5].getIntValue(); n.bendSemitones = f[6].getIntValue();
                track->notes.push_back(n);
            }
            loop.totalTicks = (int)state.getProperty("editedTotalTicks", loop.totalTicks);
            applyEditedLoop(loop);
        }
    }
}

juce::AudioProcessor* JUCE_CALLTYPE createPluginFilter()
{
    return new BackgroundJDProcessor();
}

juce::String BackgroundJDProcessor::exportMp3ToFile(const juce::File& file, int layer)
{
    auto loop = currentLoop();
    auto params = currentParameters();
    const int sr = 44100;
    double spt = 60.0 / params.bpm / backgroundjd::kPpq;
    int total = (int)(loop.totalTicks * spt * sr) + sr / 2;
    juce::AudioBuffer<float> buffer(1, total);
    buffer.clear();
    auto* data = buffer.getWritePointer(0);
    for (auto& t : loop.tracks) {
        if (layer >= 0 && (int)t.layer != layer) continue;
        for (auto& n : t.notes) {
            int start = (int)(n.startTick * spt * sr);
            int len = juce::jmax(1024, (int)(n.durationTicks * spt * sr));
            double freq = 440.0 * std::pow(2.0, (n.pitch - 69) / 12.0);
            for (int i = 0; i < len && start + i < total; ++i) {
                double decay = std::exp(-i / (sr * (n.channel == 9 ? 0.08 : 0.9)));
                double v = n.channel == 9
                    ? (n.pitch == 36 ? std::sin(2 * juce::MathConstants<double>::pi * 55.0 * i / sr) * 0.55 : 0.0)
                    : std::sin(2 * juce::MathConstants<double>::pi * freq * i / sr) * 0.25;
                data[start + i] += (float)(v * (n.velocity / 127.0) * decay);
            }
        }
    }
    // MP3 128 kbps mono via shine (LGPL), mesmo encoder do Android
    shine_config_t config;
    shine_set_config_mpeg_defaults(&config.mpeg);
    config.wave.channels = PCM_MONO;
    config.wave.samplerate = sr;
    config.mpeg.mode = MONO;
    config.mpeg.bitr = 128;
    shine_t enc = shine_initialise(&config);
    if (enc == nullptr) return "Falha ao exportar MP3.";
    file.deleteFile();
    auto stream = std::unique_ptr<juce::FileOutputStream>(file.createOutputStream());
    if (!stream) { shine_close(enc); return "Falha ao exportar MP3."; }
    const int perPass = shine_samples_per_pass(enc);
    std::vector<int16_t> pcm((size_t)perPass);
    for (int pos = 0; pos < total; pos += perPass) {
        for (int i = 0; i < perPass; ++i) {
            float v = pos + i < total ? std::tanh(data[pos + i] * 1.15f) * 0.92f : 0.0f;
            pcm[(size_t)i] = (int16_t)juce::jlimit(-32767, 32767, (int)(v * 32767.0f));
        }
        int16_t* channels[1] = { pcm.data() };
        int written = 0;
        unsigned char* out = shine_encode_buffer(enc, channels, &written);
        if (written > 0) stream->write(out, (size_t)written);
    }
    int written = 0;
    unsigned char* out = shine_flush(enc, &written);
    if (written > 0) stream->write(out, (size_t)written);
    shine_close(enc);
    stream->flush();
    return "MP3 exportado: " + file.getFullPathName();
}
