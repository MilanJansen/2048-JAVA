package training;

import game.*;
import learning.*;
import java.io.*;
import java.util.*;

/** Fixed diagnostic boards, never supplied as training examples. Stores evaluations, not invented explanations. */
public final class LearningInsights {
    public record Example(String name, Board board) { @Override public String toString() { return name; } }
    public record Probe(int selected, double[] estimates, double[][] groups) {
        public int bestMask() {
            double max = Double.NEGATIVE_INFINITY; int mask = 0;
            for (int a = 0; a < 4; a++) if (Double.isFinite(estimates[a])) {
                if (estimates[a] > max) { max = estimates[a]; mask = 0; }
                if (estimates[a] == max) mask |= 1 << a;
            }
            return mask;
        }
    }
    public record Snapshot(int game, List<Probe> probes) { @Override public String toString() { return "After " + game + " games"; } }
    public static final List<Example> EXAMPLES = List.of(
            new Example("Equal points, different merge results", Board.of(2,2,2,4, 0,4,0,0, 0,0,8,0, 0,0,0,0)),
            new Example("Few empty cells", Board.of(2,4,8,16, 4,8,16,32, 8,16,32,64, 16,32,64,0)),
            new Example("Space and tile separation", Board.of(64,0,4,64, 0,8,0,2, 4,0,8,0, 0,2,0,4)),
            new Example("Rows with different value order", Board.of(2,4,8,16, 2,8,4,16, 0,0,32,0, 0,0,0,0)));
    private LearningInsights() {}
    public static Snapshot capture(int game, Learner learner) {
        if (learner.kind() != Learner.Kind.INTERPRETABLE) return null;
        List<Probe> probes = new ArrayList<>();
        for (Example example : EXAMPLES) {
            double[] estimates = new double[4]; Arrays.fill(estimates, Double.NaN);
            double[][] groups = new double[4][BoardFacts.Group.values().length];
            int mask = example.board().legalMask();
            for (int a = 0; a < 4; a++) if ((mask & (1 << a)) != 0) {
                var evaluation = learner.explain(example.board(), Direction.at(a));
                estimates[a] = evaluation.points(); groups[a] = evaluation.grouped();
            }
            // A fixed, separate stream keeps diagnostic tie choices reproducible without affecting training.
            probes.add(new Probe(learner.action(example.board(), new RandomSource(0x494e5349474854L + probes.size())), estimates, groups));
        }
        return new Snapshot(game, List.copyOf(probes));
    }
    public static void write(DataOutputStream out, List<Snapshot> snapshots) throws IOException {
        out.writeInt(snapshots.size());
        for (Snapshot snapshot : snapshots) {
            out.writeInt(snapshot.game());
            for (Probe probe : snapshot.probes()) {
                out.writeInt(probe.selected());
                for (int a = 0; a < 4; a++) {
                    out.writeDouble(probe.estimates()[a]);
                    for (double contribution : probe.groups()[a]) out.writeDouble(contribution);
                }
            }
        }
    }
    public static List<Snapshot> read(DataInputStream in, int games, int maxSnapshots) throws IOException {
        return read(in, games, maxSnapshots, 8);
    }
    public static List<Snapshot> read(DataInputStream in, int games, int maxSnapshots, int version) throws IOException {
        int size = in.readInt();
        if (size < 0 || size > maxSnapshots) throw new IOException("Invalid insight history size");
        List<Snapshot> snapshots = new ArrayList<>(); int previous = -1;
        for (int i = 0; i < size; i++) {
            int game = in.readInt();
            if (game <= previous || game > games) throw new IOException("Invalid insight milestone");
            previous = game;
            List<Probe> probes = new ArrayList<>();
            for (Example example : EXAMPLES) {
                int preferred = in.readInt(), mask = example.board().legalMask();
                if (preferred < 0 || preferred > 3 || (mask & (1 << preferred)) == 0) throw new IOException("Invalid insight action");
                double[] estimates = new double[4]; double[][] groups = new double[4][BoardFacts.Group.values().length];
                for (int a = 0; a < 4; a++) {
                    estimates[a] = in.readDouble();
                    boolean legal = (mask & (1 << a)) != 0;
                    if (legal ? !Double.isFinite(estimates[a]) : !Double.isNaN(estimates[a])) throw new IOException("Invalid insight prediction");
                    double sum = 0;
                    for (int g = 0; g < groups[a].length - (version < 8 ? 1 : 0); g++) {
                        groups[a][g] = in.readDouble(); sum += groups[a][g];
                        if (!Double.isFinite(groups[a][g])) throw new IOException("Invalid insight contribution");
                    }
                    if (legal && Math.abs(sum - estimates[a]) > 1e-7 * Math.max(1, Math.abs(estimates[a])))
                        throw new IOException("Insight contributions do not explain prediction");
                }
                Probe probe = new Probe(preferred, estimates, groups);
                if ((probe.bestMask() & (1 << preferred)) == 0) throw new IOException("Selected insight action is not a highest estimate");
                probes.add(probe);
            }
            snapshots.add(new Snapshot(game, List.copyOf(probes)));
        }
        return snapshots;
    }
}
