#pragma once
#include <juce_audio_processors/juce_audio_processors.h>
#include "backgroundjd/Generator.h"
#include "backgroundjd/Tab.h"
#include <atomic>
#include <mutex>
#include <random>

// JD Backing — casca VST3 (Fase 1).
// Toda a regra musical mora no nucleo (core/); aqui so transporte,
// preview simples, saida MIDI e estado.
class BackgroundJDProcessor : public juce::AudioProcessor,
                              private juce::AudioProcessorValueTreeState::Listener
{
public:
    BackgroundJDProcessor();
    ~BackgroundJDProcessor() override = default;

    void prepareToPlay(double sampleRate, int samplesPerBlock) override;
    void releaseResources() override {}
    bool isBusesLayoutSupported(const BusesLayout& layouts) const override;
    void processBlock(juce::AudioBuffer<float>&, juce::MidiBuffer&) override;

    juce::AudioProcessorEditor* createEditor() override;
    bool hasEditor() const override { return true; }

    const juce::String getName() const override { return "JD Backing"; }
    bool acceptsMidi() const override { return true; }
    bool producesMidi() const override { return true; }
    bool isMidiEffect() const override { return false; }
    double getTailLengthSeconds() const override { return 0.0; }

    int getNumPrograms() override { return 1; }
    int getCurrentProgram() override { return 0; }
    void setCurrentProgram(int) override {}
    const juce::String getProgramName(int) override { return {}; }
    void changeProgramName(int, const juce::String&) override {}

    void getStateInformation(juce::MemoryBlock& destData) override;
    void setStateInformation(const void* data, int sizeInBytes) override;

    // --- API para a interface ---
    void generateNew();                 // seed nova, 100% randomica
    void regenerateSameSeed();          // aplica parametros na mesma seed
    backgroundjd::Loop currentLoop() const;
    backgroundjd::Parameters currentParameters() const;
    std::uint64_t seed() const { return seed_.load(); }
    void setSeedLocked(bool locked) { seedLocked_.store(locked); }
    bool seedLocked() const { return seedLocked_.load(); }
    juce::String exportMidiToFile(const juce::File& file, int layer = -1);
    juce::String exportMp3ToFile(const juce::File& file, int layer = -1);
    void setVariation(int v) { variation_.store(v); rebuildLoop(); }
    int variation() const { return variation_.load(); }
    bool fxOn() const { return fx_.load(); }
    bool hyperOn() const { return hyper_.load(); }
    void setFx(bool on) { fx_.store(on); }
    void setHyper(bool on) { hyper_.store(on); }
    void setInternalPlaying(bool on) { internalPlaying_.store(on); }
    bool internalPlaying() const { return internalPlaying_.load(); }
    double playheadFraction() const { return playheadFraction_.load(); }
    juce::File writeTempMidiFile();
    // Editor de MIDI: loop editado vale p/ preview/exports/drag ate GERAR NOVO
    void applyEditedLoop(const backgroundjd::Loop& loop);
    bool isEdited() const { return edited_.load(); }
    // Preview audivel de uma nota do editor (pitch/canal/velocity empacotados)
    void previewNote(int pitch, int channel, int velocity)
    { previewNote_.store(1 + pitch + channel * 128 + velocity * 16384); }

    // --- Captura da entrada p/ deteccao de tom (editor comanda, audio copia) ---
    // Buffer pre-alocado (prepareToPlay/construtor); processBlock so copia
    // amostras e atualiza atomicos, sem alocacao nem lock no thread de audio.
    void startKeyCapture();             // zera posicao/pico e liga a captura (~4 s)
    void stopKeyCapture() { captureActive_.store(false); }
    bool keyCaptureActive() const { return captureActive_.load(); }
    bool keyCaptureFinished() const { return captureFinished_.load(); }
    float keyCapturePeak() const { return capturePeak_.load(); }
    double captureSampleRate() const { return sampleRate_; }
    // Chamado pelo editor (message thread) depois da captura parar/terminar:
    // copia as amostras capturadas (mono, mix dos canais de entrada).
    std::vector<float> capturedSamples() const;

    static constexpr double kCaptureSeconds = 4.0;

    juce::AudioProcessorValueTreeState apvts;

private:
    static juce::AudioProcessorValueTreeState::ParameterLayout createLayout();
    backgroundjd::Parameters readParameters() const;
    void rebuildLoop();

    std::atomic<std::uint64_t> seed_{0};
    std::atomic<bool> seedLocked_{false};
    std::atomic<bool> fx_{false};
    std::atomic<bool> hyper_{false};
    std::atomic<bool> internalPlaying_{false};
    std::atomic<int> variation_{1};  // 0=A 1=B(base) 2=C 3=D, mesma seed
    std::atomic<double> playheadFraction_{0.0};
    std::atomic<bool> edited_{false};
    std::atomic<int> previewNote_{0};
    void parameterChanged(const juce::String&, float) override
    {
        if (edited_.load()) {
            // nao regenera por cima da edicao; so acompanha o BPM p/ exports
            std::lock_guard<std::mutex> lock(loopMutex_);
            lastParams_.bpm = (int)apvts.getRawParameterValue("bpm")->load();
            loop_.params.bpm = lastParams_.bpm;
            return;
        }
        rebuildLoop();
    }
    mutable std::mutex loopMutex_;
    backgroundjd::Loop loop_;
    backgroundjd::Parameters lastParams_;

    double sampleRate_ = 44100.0;
    // Captura de entrada: escrito so pelo thread de audio enquanto ativa,
    // lido pelo editor depois de captureActive_ cair (fim natural ou stop).
    std::vector<float> captureBuffer_;
    std::atomic<bool> captureActive_{false};
    std::atomic<bool> captureFinished_{false};
    std::atomic<int> capturePos_{0};
    std::atomic<int> captureTarget_{0};
    std::atomic<float> capturePeak_{0.0f};
    double loopPositionTicks_ = 0.0;    // posicao interna quando DAW parada
    bool wasPlaying_ = false;

    // Preview simples: vozes senoidais com envelope (guitarra/808) e ruido (bateria)
    struct Voice { int pitch = -1; int channel = 0; double phase = 0, env = 0, freq = 440;
                   std::vector<double> string; size_t stringPos = 0; };
    std::vector<Voice> voices_;
    juce::Random noiseRng_;
    double ampHp_ = 0, ampPre_ = 0, ampPost_ = 0, ampCab_ = 0, ampPres_ = 0;

    JUCE_DECLARE_NON_COPYABLE_WITH_LEAK_DETECTOR(BackgroundJDProcessor)
};
