#include "backgroundjd/Tab.h"
#include <algorithm>
#include <cmath>
#include <limits>

namespace backgroundjd {

std::vector<TabEvent> toTab(const std::vector<Note>& notesIn, const Tuning& tuning) {
    std::vector<Note> notes = notesIn;
    std::sort(notes.begin(), notes.end(),
              [](const Note& a, const Note& b) { return a.startTick < b.startTick; });
    struct Cand { int stringIndex; int fret; };
    std::vector<std::vector<Cand>> cands;
    for (auto& n : notes) {
        std::vector<Cand> cs;
        for (int s = 0; s < 6; ++s) {
            int fret = n.pitch - tuning.openNotes[s];
            if (fret >= 0 && fret <= tuning.maxFret) cs.push_back({s, fret});
        }
        if (cs.empty()) {  // fora do braco: transpõe para a oitava tocavel
            int p = n.pitch;
            while (p < tuning.openNotes[5]) p += 12;
            while (p > tuning.openNotes[0] + tuning.maxFret) p -= 12;
            for (int s = 0; s < 6; ++s) {
                int fret = p - tuning.openNotes[s];
                if (fret >= 0 && fret <= tuning.maxFret) cs.push_back({s, fret});
            }
        }
        cands.push_back(cs);
    }
    if (notes.empty()) return {};
    // DP: custo = deslocamento de casa + salto de corda + penalidade casa alta
    const double INF = std::numeric_limits<double>::infinity();
    std::vector<std::vector<double>> cost(notes.size());
    std::vector<std::vector<int>> parent(notes.size());
    for (size_t i = 0; i < notes.size(); ++i) {
        cost[i].assign(cands[i].size(), INF);
        parent[i].assign(cands[i].size(), -1);
        for (size_t j = 0; j < cands[i].size(); ++j) {
            double own = cands[i][j].fret * 0.05;  // prefere regiao media/grave
            if (i == 0) { cost[i][j] = own + std::abs(cands[i][j].fret - 7) * 0.2; continue; }
            for (size_t k = 0; k < cands[i - 1].size(); ++k) {
                double move = std::abs(cands[i][j].fret - cands[i - 1][k].fret) * 1.0
                            + std::abs(cands[i][j].stringIndex - cands[i - 1][k].stringIndex) * 0.6;
                double total = cost[i - 1][k] + move + own;
                if (total < cost[i][j]) { cost[i][j] = total; parent[i][j] = (int)k; }
            }
        }
    }
    std::vector<int> choice(notes.size(), 0);
    size_t last = notes.size() - 1;
    choice[last] = (int)(std::min_element(cost[last].begin(), cost[last].end()) - cost[last].begin());
    for (size_t i = last; i > 0; --i) choice[i - 1] = parent[i][choice[i]];

    std::vector<TabEvent> out;
    for (size_t i = 0; i < notes.size(); ++i) {
        TabEvent e;
        e.startTick = notes[i].startTick;
        e.durationTicks = notes[i].durationTicks;
        e.pitch = notes[i].pitch;
        e.stringIndex = cands[i][choice[i]].stringIndex;
        e.fret = cands[i][choice[i]].fret;
        if (i > 0) {
            int dp = notes[i].pitch - notes[i - 1].pitch;
            bool sameString = e.stringIndex == out.back().stringIndex;
            if (std::abs(dp) >= 12) e.technique = 't';            // salto de oitava: tapping
            else if (sameString && dp > 0 && dp <= 4) e.technique = 'h';
            else if (sameString && dp < 0 && dp >= -4) e.technique = 'p';
            else if (sameString && std::abs(dp) > 4) e.technique = '/';
        }
        out.push_back(e);
    }
    return out;
}

std::string renderAsciiTab(const std::vector<TabEvent>& events, int ticksPerBar) {
    if (events.empty()) return "";
    int totalTicks = 0;
    for (auto& e : events) totalTicks = std::max(totalTicks, e.startTick + e.durationTicks);
    int bars = (totalTicks + ticksPerBar - 1) / ticksPerBar;
    const int step = kPpq / 4;  // semicolcheia por coluna
    const char* names[6] = {"e", "B", "G", "D", "A", "E"};
    std::string out;
    for (int s = 0; s < 6; ++s) {
        out += names[s];
        out += "|";
        for (int bar = 0; bar < bars; ++bar) {
            int cols = ticksPerBar / step;
            std::vector<std::string> cells(cols, "---");
            for (auto& e : events) {
                if (e.stringIndex != s) continue;
                int tick = e.startTick - bar * ticksPerBar;
                if (tick < 0 || tick >= ticksPerBar) continue;
                int col = tick / step;
                std::string cell = std::to_string(e.fret);
                if (e.technique) cell = std::string(1, e.technique) + cell;
                while (cell.size() < 3) cell += "-";
                cells[col] = cell.substr(0, 3);
            }
            for (auto& c : cells) out += c;
            out += "|";
        }
        out += "\n";
    }
    return out;
}

} // namespace backgroundjd
