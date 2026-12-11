package learning;

import game.*;
import java.nio.file.*;
import java.util.*;

/**
 * Step 2 of the v14 plan (experiment only, not part of the app).
 * Same inputs as lean v8: named board facts, lean relational tables (run with -Dlab.lean=true) and the preview.
 * New learning rule: after every move, one update of the previous move's value toward
 * (its points + value of the move chosen now), or toward its points when the game ends. No replay, no delayed copy.
 * Each weight has its own temporal-coherence step size |E|/A (Jaskowski 2016), scaled by beta / (sum of squared inputs).
 * Greedy play with random ties; randomness comes from tile spawns. All weights start at zero (random play).
 * Usage: java -Dlab.lean=true -cp target/classes:target/experiment learning.OnlineLeanExperiment outDir games seed beta [evalSeed]
 */
public final class OnlineLeanExperiment {
    static final double SCALE = Learner.SCORE_SCALE;
    final BoardFacts.Cache factsCache = new BoardFacts.Cache();
    final RelationalModel.Cache relCache = new RelationalModel.Cache();
    final PreviewModel.Cache previewCache = new PreviewModel.Cache();
    final double[] fw, fe, fa, pw, pe, pa;          // facts / preview: weight, E, A
    final Map<Long, double[]> rel = new HashMap<>(); // relational: {weight, E, A}
    final double beta;
    final int[] idx = new int[AdditiveModel.sparseCapacity()];
    final double[] amt = new double[AdditiveModel.sparseCapacity()];
    final double[] pg = new double[PreviewModel.SIZE];
    long updates;
    /** -Dlab.nopreview=true: leave the preview out of value and updates (v14 preview question, 10 Dec). */
    static final boolean NO_PREVIEW = Boolean.getBoolean("lab.nopreview");

    OnlineLeanExperiment(double beta) {
        this.beta = beta;
        int n = AdditiveModel.parameters();
        fw = new double[n]; fe = new double[n]; fa = new double[n];
        pw = new double[PreviewModel.SIZE]; pe = new double[PreviewModel.SIZE]; pa = new double[PreviewModel.SIZE];
    }

    double value(byte[] cells, int action) {
        int n = AdditiveModel.sparse(factsCache.get(cells, action), idx, amt);
        double v = 0;
        for (int i = 0; i < n; i++) v += fw[idx[i]] * amt[i];
        for (long key : relCache.get(cells, action).keys) { double[] w = rel.get(key); if (w != null) v += w[0]; }
        if (!NO_PREVIEW) v += PreviewModel.dot(previewCache.get(cells, action), pw);
        return v;
    }

    int choose(Board board, RandomSource ties) {
        int legal = board.legalMask(); if (legal == 0) return -1;
        byte[] cells = board.cells(); double best = Double.NEGATIVE_INFINITY; int mask = 0;
        for (int a = 0; a < 4; a++) if ((legal & (1 << a)) != 0) {
            double v = value(cells, a);
            if (v > best) { best = v; mask = 0; }
            if (v == best) mask |= 1 << a;
        }
        return Learner.randomAction(mask, ties);
    }

    private static double step(double e, double a) { return a == 0 ? 1 : Math.abs(e) / a; }

    /** One TD update of (cells, action) toward target (scaled units). */
    void update(byte[] cells, int action, double target) {
        double delta = target - value(cells, action);
        int n = AdditiveModel.sparse(factsCache.get(cells, action), idx, amt);
        var relational = relCache.get(cells, action).keys;
        Arrays.fill(pg, 0); if (!NO_PREVIEW) PreviewModel.accumulate(previewCache.get(cells, action), 1, pg);
        double norm = 0;
        for (int i = 0; i < n; i++) norm += amt[i] * amt[i];
        Map<Long, Integer> counts = new HashMap<>();
        for (long key : relational) counts.merge(key, 1, Integer::sum);
        for (int c : counts.values()) norm += c * c;
        for (double g : pg) norm += g * g;
        double rate = beta / norm;
        for (int i = 0; i < n; i++) if (amt[i] != 0) {
            int j = idx[i]; double g = delta * amt[i];
            fw[j] += rate * step(fe[j], fa[j]) * g; fe[j] += g; fa[j] += Math.abs(g);
        }
        for (var entry : counts.entrySet()) {
            double[] w = rel.computeIfAbsent(entry.getKey(), k -> new double[3]); double g = delta * entry.getValue();
            w[0] += rate * step(w[1], w[2]) * g; w[1] += g; w[2] += Math.abs(g);
        }
        for (int j = 0; j < pg.length; j++) if (pg[j] != 0) {
            double g = delta * pg[j];
            pw[j] += rate * step(pe[j], pa[j]) * g; pe[j] += g; pa[j] += Math.abs(g);
        }
        updates++;
    }

    long[] trainGame(long seed) {
        RandomSource spawn = new RandomSource(seed), ties = new RandomSource(seed ^ 0x414354494f4eL);
        Board board = Board.start(spawn);
        byte[] prevCells = null; int prevAction = -1; double prevPoints = 0;
        int action;
        while ((action = choose(board, ties)) >= 0) {
            byte[] cells = board.cells();
            if (prevCells != null) update(prevCells, prevAction, prevPoints / SCALE + value(cells, action));
            long before = board.score();
            board = board.step(Direction.at(action), spawn);
            prevCells = cells; prevAction = action; prevPoints = board.score() - before;
        }
        if (prevCells != null) update(prevCells, prevAction, prevPoints / SCALE);
        return new long[]{board.score(), board.moves(), board.maxTile()};
    }

    long[] evaluate(int count, long seed) {
        long[] scores = new long[count]; RandomSource seeds = new RandomSource(seed);
        for (int i = 0; i < count; i++) {
            long s = seeds.nextLong();
            RandomSource spawn = new RandomSource(s), ties = new RandomSource(s ^ 0x414354494f4eL);
            Board board = Board.start(spawn); int a;
            while ((a = choose(board, ties)) >= 0) board = board.step(Direction.at(a), spawn);
            scores[i] = board.score();
        }
        return scores;
    }

    static String stats(long[] v) {
        double m = Arrays.stream(v).average().orElseThrow(), ss = 0; for (long x : v) ss += (x - m) * (x - m);
        return String.format(Locale.ROOT, "%.0f +/- %.0f", m, 1.972 * Math.sqrt(ss / (v.length - 1) / v.length));
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]); int games = Integer.parseInt(args[1]); long seed = Long.parseLong(args[2]);
        double beta = Double.parseDouble(args[3]); long evalSeed = args.length > 4 ? Long.parseLong(args[4]) : 202612081946L;
        if (Files.exists(out)) throw new IllegalStateException("Choose a new output directory");
        Files.createDirectories(out);
        if (!RelationalModel.LEAN) System.out.println("WARNING: lab.lean is off");
        var learner = new OnlineLeanExperiment(beta);
        RandomSource seeds = new RandomSource(seed);
        StringBuilder csv = new StringBuilder("game,score,moves,max_tile\n");
        long moves = 0, start = System.nanoTime(); long[] window = new long[100];
        for (int g = 1; g <= games; g++) {
            long[] r = learner.trainGame(seeds.nextLong()); moves += r[1]; window[(g - 1) % 100] = r[0];
            csv.append(g).append(',').append(r[0]).append(',').append(r[1]).append(',').append(r[2]).append('\n');
            if (g % 100 == 0) System.out.printf(Locale.ROOT, "game %d: last-100 training mean %.0f; %.4f ms/move%n",
                    g, Arrays.stream(window).average().orElseThrow(), (System.nanoTime() - start) / 1e6 / moves);
        }
        double seconds = (System.nanoTime() - start) / 1e9;
        Files.writeString(out.resolve("games.csv"), csv);
        long[] scores = learner.evaluate(200, evalSeed);
        StringBuilder h = new StringBuilder("seed_index,score\n"); for (int i = 0; i < 200; i++) h.append(i + 1).append(',').append(scores[i]).append('\n');
        Files.writeString(out.resolve("holdout-scores.csv"), h);
        String line = String.format(Locale.ROOT, "online preview=%s beta=%s games=%d trainSeconds=%.0f moves=%d msPerMove=%.4f relationalEntries=%d updates=%d evalSeed=%d holdoutMean=%s",
                !NO_PREVIEW, beta, games, seconds, moves, seconds * 1000 / moves, learner.rel.size(), learner.updates, evalSeed, stats(scores));
        System.out.println(line); Files.writeString(out.resolve("summary.txt"), line + "\n");
    }
}
