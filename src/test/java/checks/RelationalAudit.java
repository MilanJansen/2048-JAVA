package checks;

import game.*;
import learning.*;
import training.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Optional frozen behavioural audit. Human strategy measurements are never used as training rewards. */
public final class RelationalAudit {
    private static int uniqueLargest(Board board) {
        byte[] cells = board.cells(); int position = 0, count = 0;
        for (int i = 1; i < 16; i++) if (cells[i] > cells[position]) position = i;
        for (int cell : cells) if (cell == cells[position]) count++;
        return count == 1 ? position : -1;
    }
    private static int closeNeighbours(Board board, int position) {
        byte[] cells = board.cells(); int result = 0;
        for (int i = 0; i < 16; i++) if (Math.abs(i / 4 - position / 4) + Math.abs(i % 4 - position % 4) == 1
                && cells[i] > 0 && Math.abs(cells[i] - cells[position]) <= 1) result++;
        return result;
    }
    private static String hash(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException("CHECKPOINT OUTPUT_DIRECTORY EVALUATION_GAMES EVALUATION_SEED");
        Path checkpoint = Path.of(args[0]), directory = Path.of(args[1]); Files.createDirectories(directory);
        String originalHash = hash(checkpoint);
        TrainingState state = Checkpoint.load(checkpoint); Learner learner = state.learner;
        int games = Integer.parseInt(args[2]); long root = Long.parseLong(args[3]);
        RandomSource seeds = new RandomSource(root);
        long[] scores = new long[games];
        long eligible = 0, corner = 0, retainPossible = 0, dislodged = 0, closePossible = 0, closeLost = 0, reach2048 = 0;
        double openings = 0, terminals = 0, terminalRewards = 0;
        long certainEnds = 0; double certainEndPrediction = 0, certainEndReward = 0;
        StringBuilder perGame = new StringBuilder("game,score,max_tile,opening_estimate,terminal_estimate,terminal_reward\n");
        for (int game = 0; game < games; game++) {
            long seed = seeds.nextLong(); RandomSource spawn = new RandomSource(seed), choice = new RandomSource(seed ^ 0x414354494f4eL);
            Board board = Board.start(spawn); double opening = 0, terminal = 0; long terminalReward = 0;
            while (!board.gameOver()) {
                int action = learner.action(board, choice), anchor = uniqueLargest(board);
                double estimate = learner.predictions(board)[action];
                if (board.moves() == 0) opening = estimate;
                if (board.maxTile() >= 256 && anchor >= 0) {
                    eligible++; boolean inCorner = RelationalModel.borders(anchor) == 2;
                    if (inCorner) corner++;
                    int beforeClose = closeNeighbours(board, anchor), selectedDestination = -1, selectedClose = -1;
                    boolean canRetain = false, canKeepNeighbours = false;
                    for (Direction direction : Direction.values()) if ((board.legalMask() & (1 << direction.ordinal())) != 0) {
                        var moved = board.analyze(direction);
                        int destination = moved.tiles().stream().filter(tile -> tile.from() == anchor).findFirst().orElseThrow().to();
                        int afterClose = closeNeighbours(moved.board(), destination);
                        canRetain |= destination == anchor;
                        canKeepNeighbours |= afterClose >= beforeClose;
                        if (direction.ordinal() == action) { selectedDestination = destination; selectedClose = afterClose; }
                    }
                    if (inCorner && canRetain) { retainPossible++; if (selectedDestination != anchor) dislodged++; }
                    if (beforeClose > 0 && canKeepNeighbours) { closePossible++; if (selectedClose < beforeClose) closeLost++; }
                }
                Board next = board.step(Direction.at(action), spawn);
                if (next.gameOver()) {
                    terminal = estimate; terminalReward = next.score() - board.score();
                    if (board.slide(Direction.at(action)).spawnOutcomes().stream().allMatch(s -> s.board().gameOver())) {
                        certainEnds++; certainEndPrediction += estimate; certainEndReward += terminalReward;
                    }
                }
                board = next;
            }
            scores[game] = board.score(); openings += opening; terminals += terminal; terminalRewards += terminalReward;
            if (board.maxTile() >= 2048) reach2048++;
            perGame.append(String.format(Locale.ROOT, "%d,%d,%d,%.6f,%.6f,%d%n", game + 1, board.score(), board.maxTile(), opening, terminal, terminalReward));
        }
        var evaluation = new TrainingState.Evaluation(state.games.size(), scores, scores);
        String report = String.format(Locale.ROOT,
                "Model: %s%nSHA256: %s%nMethod: %s%nTraining games: %d%nTraining root seed: %d%nFrozen evaluation root: %d; games: %d%n"
                + "Mean score: %.3f +/- %.3f (approximate 95%% margin)%nBelow 5000: %d%nReached 2048: %d%n"
                + "Mean opening estimate: %.3f%nMean final-move estimate: %.3f; actual final-move reward: %.3f%n"
                + "Guaranteed-terminal actions: %d; mean estimate: %.3f; exact remaining reward: %.3f%n"
                + "Unique-largest positions at tile >=256: %d%nLargest in corner: %d / %d (%.3f%%)%n"
                + "Dislodges corner when retention is possible: %d / %d (%.3f%%)%n"
                + "Loses equal/one-stage neighbour when preserving count is possible: %d / %d (%.3f%%)%n"
                + "Relational learned entries: %d%nRates describe encountered positions, not independent trials or optimal-play rules.%n",
                checkpoint.toAbsolutePath(), originalHash, learner.learningMethod(), state.games.size(), state.seed, root, games,
                evaluation.mean(), evaluation.margin95(), Arrays.stream(scores).filter(x -> x < 5000).count(), reach2048,
                openings / games, terminals / games, terminalRewards / games,
                certainEnds, certainEndPrediction / certainEnds, certainEndReward / certainEnds, eligible,
                corner, eligible, 100.0 * corner / eligible, dislodged, retainPossible, 100.0 * dislodged / retainPossible,
                closeLost, closePossible, 100.0 * closeLost / closePossible, learner.relationalParameters());
        System.out.print(report);
        Files.writeString(directory.resolve("audit.txt"), report); Files.writeString(directory.resolve("scores.csv"), perGame);
        Board example = Board.of(512,256,64,4, 32,16,8,4, 2,4,0,2, 0,2,0,0);
        var comparison = MoveExplanation.compare(learner, example, Direction.UP, Direction.DOWN);
        StringBuilder reasons = new StringBuilder("Fixed illustration; no action is assigned a desired label.\n" + comparison.narrative() + "\n\n");
        for (var reason : comparison.reasons()) reasons.append(String.format(Locale.ROOT, "%+.4f %s%n UP: %s%n DOWN: %s%n",
                reason.advantage(), reason.name(), reason.chosenFact(), reason.alternativeFact()));
        Files.writeString(directory.resolve("anchor-example.txt"), reasons);
        if (!originalHash.equals(hash(checkpoint))) throw new AssertionError("Audit changed the checkpoint");
    }
}
