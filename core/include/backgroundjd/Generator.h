#pragma once
// JD Backing - nucleo de geracao procedural (C++17, sem dependencias).
// Compartilhado entre o plugin VST3 (Windows/JUCE) e o app Android (APK/JUCE).
#include <cstdint>
#include <string>
#include <vector>

namespace backgroundjd {

enum class Scale { Major, NaturalMinor, HarmonicMinor, Dorian, Phrygian, Lydian, Mixolydian };
enum class Layer { Melody = 0, Chords = 1, Bass = 2, Drums = 3 };
// Backing: so a base (acordes longos, baixo sustentado, groove com respiro),
// deixando espaco para o musico tocar a guitarra por cima. Full: base +
// linha melodica estilo tapping.
enum class Mode { Backing, Full };
// Groove da base. Trap: half-time ~140-150 BPM, caixa so no tempo 3,
// chimbal em semicolcheias com rolls, 808 longo na fundamental
// guitarra limpa espacada por cima.
enum class Groove { Trap, Rock };
// Estilos independentes por camada: trocaveis na mesma seed, sem alterar
// as outras camadas (a seed e consumida na mesma ordem por camada).
// BossaMath/Funk/Drill/Lofi: grooves firmes no grid (padrao de bumbo da
// seed repetido todo compasso, caixa fixa, variacao so no ultimo compasso);
// com eles o baixo segue os hits do bumbo.
enum class DrumStyle { Trap, Rock, MathRock, BossaMath, Funk, Drill, Lofi };
enum class BassStyle { Trap808, Sustained, Groove };
enum class ChordStyle { Arpeggio, Sustained, Stabs };
enum class MelodyStyle { Sparse, Tapping, Off };

struct Note {
    int startTick = 0;
    int durationTicks = 0;
    int pitch = 60;      // MIDI 0-127 (bateria: nota GM)
    int velocity = 90;   // 1-127
    int channel = 0;     // 0 melodia, 1 acordes, 2 baixo, 9 bateria
    int bendSemitones = 0;  // slide de pitch bend (808 moderno)
};

struct Track {
    std::string name;
    Layer layer = Layer::Melody;
    std::vector<Note> notes;
};

struct Parameters {
    int rootNote = 4;            // 0=C ... 4=E
    Scale scale = Scale::NaturalMinor;
    int bpm = 152;  // faixa das referencias (123-163)
    int beatsPerBar = 4;         // numerador (4/4, 7/8 usa beatsPerBar=7, beatUnit=8)
    int beatUnit = 4;
    int bars = 4;
    double complexity = 0.35;    // 0..1 (padrao simples e tocavel; = Android)
    double humanize = 0.08;      // 0..1 (= Android)
    std::uint64_t seed = 42;  // 2^64 seeds: na pratica, nunca repete
    Mode mode = Mode::Backing;
    Groove groove = Groove::Trap;
    DrumStyle drumStyle = DrumStyle::Trap;
    BassStyle bassStyle = BassStyle::Trap808;
    ChordStyle chordStyle = ChordStyle::Arpeggio;
    MelodyStyle melodyStyle = MelodyStyle::Sparse;
    // Registros controlaveis no plugin (oitavas, -2..+1)
    int bassOctave = -1;     // 808 grave
    int chordOctave = -1;    // acordes na regiao grave da guitarra
    int melodyOctave = -1;   // melodia sentada junto da base
    double bassBoost = 1.0;  // 0..1: velocity/duracao do 808
    bool layers[4] = {true, true, true, true};
};

struct Loop {
    Parameters params;
    std::vector<Track> tracks;
    int totalTicks = 0;
};

inline constexpr int kPpq = 480;

// Gera o loop completo. Deterministico: mesmos parametros+seed = mesmo resultado.
Loop generate(const Parameters& params);

// Escreve arquivo MIDI formato 1 (uma trilha por camada).
bool writeMidiFile(const Loop& loop, const std::string& path);

// Serializa o MIDI em memoria (para drag & drop / compartilhar).
std::vector<std::uint8_t> midiBytes(const Loop& loop);
// layer: -1 = completo; 0..3 = so aquela camada (Melodia/Acordes/Baixo/Bateria)
std::vector<std::uint8_t> midiBytes(const Loop& loop, int layer);

} // namespace backgroundjd
