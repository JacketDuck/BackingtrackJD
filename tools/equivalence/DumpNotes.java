// Dump canonico das notas geradas (lado Java), para o teste de
// equivalencia com o core C++. Mesmos argumentos do dump_notes.cpp
// (inteiros; doubles em milesimos).
import com.backgroundjd.app.Generator;

public class DumpNotes {
    public static void main(String[] args) {
        if (args.length != 18) {
            System.err.println("uso: DumpNotes <18 argumentos>");
            System.exit(2);
        }
        Generator.Params p = new Generator.Params();
        p.seed = Long.parseUnsignedLong(args[0]);
        p.rootNote = Integer.parseInt(args[1]);
        p.scale = Integer.parseInt(args[2]);
        p.bpm = Integer.parseInt(args[3]);
        p.beatsPerBar = Integer.parseInt(args[4]);
        p.beatUnit = Integer.parseInt(args[5]);
        p.bars = Integer.parseInt(args[6]);
        p.complexity = Integer.parseInt(args[7]) / 1000.0;
        p.humanize = Integer.parseInt(args[8]) / 1000.0;
        p.mode = Integer.parseInt(args[9]);
        p.drumStyle = Integer.parseInt(args[10]);
        p.bassStyle = Integer.parseInt(args[11]);
        p.chordStyle = Integer.parseInt(args[12]);
        p.melodyStyle = Integer.parseInt(args[13]);
        p.bassOctave = Integer.parseInt(args[14]);
        p.chordOctave = Integer.parseInt(args[15]);
        p.melodyOctave = Integer.parseInt(args[16]);
        p.bassBoost = Integer.parseInt(args[17]) / 1000.0;
        Generator.Loop loop = Generator.generate(p);
        System.out.println("total " + loop.totalTicks);
        for (Generator.Track t : loop.tracks) {
            System.out.println("track " + t.layer + " " + t.name + " " + t.notes.size());
            for (Generator.Note n : t.notes)
                System.out.println(n.start + " " + n.dur + " " + n.pitch + " "
                        + n.vel + " " + n.channel + " " + n.bend);
        }
    }
}
