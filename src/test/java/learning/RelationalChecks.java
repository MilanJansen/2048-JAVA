package learning;

import game.*;
import training.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/** Representation and learning-contract checks, not assertions that a human strategy is optimal. */
public final class RelationalChecks {
    private static int checks;
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
    private static AdditiveModel.Contribution named(List<AdditiveModel.Contribution> facts, String name) {
        return facts.stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
    }
    public static int run(Path root) throws Exception {
        checks = 0;
        Board source = Board.of(512,256,64,4, 32,16,8,4, 2,4,0,2, 0,2,0,0);
        RelationalModel relations = new RelationalModel();
        var down = relations.explain(source, Direction.DOWN);
        String movement = named(down, "Position change of tile from r1c1").observation();
        check(movement.contains("512 (largest (possibly tied)), r1c1 (corner) -> r2c1 (edge)"), "Track tile identity and relative size through a corner-to-edge move");
        String neighbours = named(down, "Neighbour changes of tile from r1c1").observation();
        check(neighbours.contains("-1 stage(s) relative to this tile: 1 -> 0"), "Represent losing a neighbour one stage below without rewarding or penalizing it");
        var up = relations.explain(source, Direction.UP);
        check(named(up, "Neighbour changes of tile from r1c1").observation().contains("-1 stage(s) relative to this tile: 1 -> 1"), "Distinguish preserving the same neighbour relation");
        check(up.stream().allMatch(c -> c.points() == 0) && down.stream().allMatch(c -> c.points() == 0), "All structural observations start neutral");
        Board merging = Board.of(2,2,0,0, 16,0,0,0, 0,0,0,0, 0,0,0,0);
        var mergeFacts = relations.explain(merging, Direction.LEFT);
        check(named(mergeFacts, "Position change of tile from r1c2").observation().contains("merges into 4"), "Merging source tiles remain traceable");
        check(named(mergeFacts, "Neighbour changes of tile from r1c2").observation().contains("relative to the merged tile"), "Neighbour changes explain the reference value after merging");
        Board tied = Board.of(512,2,4,8, 0,0,0,0, 0,0,0,0, 0,512,8,16);
        check(relations.explain(tied, Direction.LEFT).stream().filter(c -> c.name().startsWith("Resulting tile value")
                && c.observation().contains("512, largest (possibly tied)")).count() == 2, "All tied largest tiles retain the same relative rank");
        RandomSource random = new RandomSource(983);
        Board board = source;
        for (int step = 0; step < 100; step++) {
            if (board.gameOver()) board = Board.start(random);
            int action = Learner.randomAction(board.legalMask(), random);
            long[] expected = relations.features(board.cells(), action).keys.clone(); Arrays.sort(expected);
            for (int reflection = 0; reflection < 2; reflection++) for (int rotation = 0; rotation < 4; rotation++) {
                byte[] transformed = new byte[16];
                for (int cell = 0; cell < 16; cell++) transformed[transform(cell, reflection, rotation)] = board.cells()[cell];
                int changedAction = reflection == 0 ? action : (4 - action) % 4;
                changedAction = (changedAction + rotation) % 4;
                long[] actual = relations.features(transformed, changedAction).keys.clone(); Arrays.sort(actual);
                check(Arrays.equals(expected, actual), "Rotations/reflections share identical relational entries and activation counts");
            }
            board = board.step(Direction.at(action), random);
        }
        AdditiveModel additive = new AdditiveModel();
        byte[][] one = {source.cells()}; int[] action = {Direction.DOWN.ordinal()};
        for (int i = 0; i < 160; i++) additive.fitContextual(one, action, new double[]{200}, relations);
        double estimate = additive.predict(one[0])[action[0]] + relations.predict(one[0], action[0]);
        check(Math.abs(estimate - 200) < .1, "Joint model can learn a positive numerical target");
        byte[][] batch = new byte[32][]; int[] actions = new int[32]; double[] targets = new double[32];
        Arrays.fill(batch, one[0]); Arrays.fill(actions, action[0]); Arrays.fill(targets, estimate + .5); targets[31] = 0;
        additive.fitContextual(batch, actions, targets, relations);
        double corrected = additive.predict(one[0])[action[0]] + relations.predict(one[0], action[0]);
        check(corrected < estimate, "A large downward error must outweigh 31 small upward errors instead of being clipped into the opposite batch direction");
        for (int i = 0; i < 160; i++) additive.fitContextual(one, action, new double[]{-1}, relations);
        check(additive.predict(one[0])[action[0]] + relations.predict(one[0], action[0]) < -.99, "Relationships can learn negative as well as positive contributions");
        double explained = additive.explain(source, Direction.DOWN).points()
                + relations.explain(source, Direction.DOWN).stream().mapToDouble(AdditiveModel.Contribution::points).sum();
        check(Math.abs(explained - (additive.predict(one[0])[action[0]] + relations.predict(one[0], action[0])) * Learner.SCORE_SCALE) < 1e-8,
                "Exact explanation sum includes every relational parameter used for prediction");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        relations.write(new DataOutputStream(bytes));
        RelationalModel restored = RelationalModel.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())), new RelationalModel.Cache());
        check(relations.predict(one[0], action[0]) == restored.predict(one[0], action[0]), "Sparse entries persist without changing predictions");
        legacyV5(root, source);
        return checks;
    }
    private static int transform(int cell, int reflection, int rotation) {
        int row = cell / 4, col = reflection == 0 ? cell % 4 : 3 - cell % 4;
        for (int i = 0; i < rotation; i++) { int old = row; row = col; col = 3 - old; }
        return row * 4 + col;
    }
    private static byte[] bytes(Learner learner) throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream(); learner.write(new DataOutputStream(result)); return result.toByteArray();
    }
    private static void legacyV5(Path root, Board board) throws Exception {
        Learner original = Learner.version5ForCompatibility(777);
        original.completeEpisode(new byte[][]{board.cells()}, new int[]{2}, new long[]{0}, 400, 1);
        Path file = root.resolve("legacy-v5.model");
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(file)))) {
            out.writeInt(0x32303438); out.writeInt(5); out.writeLong(777); out.writeInt(100); out.writeInt(2);
            out.writeLong(777); out.writeInt(0); out.writeLong(0); out.writeDouble(-1);
            byte[] current = bytes(original);
            out.write(current, 0, 5); out.write(current, 7, current.length - 8); // v5 has neither presence byte nor v8 footer
            out.writeInt(0); out.writeInt(0); out.writeInt(0); out.writeBoolean(false); new OutcomeReview(777).write(out);
        }
        TrainingState old = Checkpoint.load(file);
        check(!old.learner.relationalLearning() && old.learner.stableLearning(), "v5 loads its exact original model and optimizer");
        check(Arrays.equals(bytes(original), bytes(old.learner)), "v5 load does not reinterpret weights or RNGs");
        Path saved = root.resolve("v5-in-v6-container.model"); Checkpoint.save(saved, old);
        Learner copy = Checkpoint.load(saved).learner;
        original.completeEpisode(new byte[][]{board.cells()}, new int[]{2}, new long[]{0}, 200, 2);
        copy.completeEpisode(new byte[][]{board.cells()}, new int[]{2}, new long[]{0}, 200, 2);
        check(Arrays.equals(bytes(original), bytes(copy)), "v5 continues identically after saving in a v6 container");
    }
}
