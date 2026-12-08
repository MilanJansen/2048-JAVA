package training;

import game.RandomSource;
import learning.Learner;
import learning.ExplorationSchedule;
import java.util.ArrayList;
import java.util.List;

public final class TrainingState {
    public record GameResult(int game, int session, long seed, long score, long maxTile,
                             int moves, double epsilon, double loss, ExplorationSchedule.Report explorationReport) {
        public GameResult(int game, int session, long seed, long score, long maxTile, int moves, double epsilon, double loss) {
            this(game, session, seed, score, maxTile, moves, epsilon, loss, ExplorationSchedule.Report.legacy());
        }
    }
    public record Evaluation(int game, long[] scores, long[] randomScores) {
        public double mean() { return meanOf(scores); }
        public double baseline() { return meanOf(randomScores); }
        public double margin95() {
            if (scores.length < 2) return 0;
            double mean = mean(), sum = 0;
            for (long score : scores) sum += (score - mean) * (score - mean);
            return 1.96 * Math.sqrt(sum / (scores.length - 1)) / Math.sqrt(scores.length);
        }
    }

    public final long seed;
    public RandomSource gameRandom;
    public Learner learner;
    public boolean reviewEnabled = true;
    public OutcomeReview reviews;
    public final int evaluateEvery, evaluationGames;
    public int session;
    public long trainingMillis;
    public double bestEvaluation = -1;
    public final List<GameResult> games = new ArrayList<>();
    public final List<Evaluation> evaluations = new ArrayList<>();
    public final List<LearningInsights.Snapshot> insights = new ArrayList<>();

    public TrainingState(long seed, int evaluateEvery, int evaluationGames) {
        this(seed, evaluateEvery, evaluationGames, new Learner(seed ^ 0x4c4541524eL));
    }
    public TrainingState(long seed, int evaluateEvery, int evaluationGames, Learner.Kind kind) {
        this(seed, evaluateEvery, evaluationGames, new Learner(seed ^ 0x4c4541524eL, kind));
    }
    TrainingState(long seed, int evaluateEvery, int evaluationGames, Learner learner) {
        if (evaluateEvery < 1 || evaluationGames < 1 || evaluationGames > 10000)
            throw new IllegalArgumentException("Evaluation interval must be positive; evaluation games must be 1..10000");
        this.seed = seed;
        this.evaluateEvery = evaluateEvery;
        this.evaluationGames = evaluationGames;
        this.learner = learner;
        reviews = new OutcomeReview(seed);
        gameRandom = new RandomSource(seed);
    }
    public static double meanOf(long[] values) {
        if (values.length == 0) return 0;
        double sum = 0;
        for (long value : values) sum += value;
        return sum / values.length;
    }
    public double recentAverage() {
        return games.stream().skip(Math.max(0, games.size() - 100)).mapToLong(GameResult::score).average().orElse(0);
    }
}
