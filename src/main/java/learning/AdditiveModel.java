package learning;

import game.*;
import java.io.*;
import java.util.*;

/** Learned piecewise-linear value curves and explicit bilinear interactions, in scaled score units. */
public final class AdditiveModel {
    private static final double LEGACY_STEP_SIZE = .15, LEGACY_HUBER_THRESHOLD = 4;
    private static final double STABLE_INITIAL_STEP = .20, STABLE_MINIMUM_STEP = .004,
            STABLE_HUBER_THRESHOLD = 8, CONFIDENCE_SCALE = 1_024;
    public record Contribution(String name, BoardFacts.Group group, String observation, double points) {}
    public record Evaluation(Direction direction, double points, List<Contribution> contributions) {
        public double[] grouped() {
            double[] groups = new double[BoardFacts.Group.values().length];
            for (Contribution c : contributions) groups[c.group().ordinal()] += c.points();
            return groups;
        }
    }
    private record Term(String name, BoardFacts.Group group, int first, int second, int offset, int width) {}
    private static final List<Term> TERMS;
    private static final int SIZE;
    static {
        List<Term> terms = new ArrayList<>(); int offset = 1;
        for (int i = 0; i < BoardFacts.DEFINITIONS.size(); i++) {
            var d = BoardFacts.DEFINITIONS.get(i);
            terms.add(new Term(d.name(), d.group(), i, -1, offset, 1)); offset += d.maximum() + 1;
        }
        for (var interaction : BoardFacts.INTERACTIONS) {
            int width = BoardFacts.DEFINITIONS.get(interaction.second()).maximum() + 1;
            terms.add(new Term(interaction.name(), interaction.group(), interaction.first(), interaction.second(), offset, width));
            offset += (BoardFacts.DEFINITIONS.get(interaction.first()).maximum() + 1) * width;
        }
        TERMS = List.copyOf(terms); SIZE = offset;
    }
    private final double[] weights = new double[SIZE];
    /** Weighted activation counts make well-supported facts progressively harder to overwrite. */
    private final double[] evidence = new double[SIZE];
    private final BoardFacts.Cache cache;
    private long updates;
    public AdditiveModel() { this(new BoardFacts.Cache()); }
    AdditiveModel(BoardFacts.Cache cache) { this.cache = cache; }
    public long updates() { return updates; }
    /** Live weight array for the online (v14) learner, which owns its own step-size state. */
    double[] weightArray() { return weights; }
    BoardFacts.Action facts(byte[] cells, int action) { return cache.get(cells, action); }
    public static int parameters() { return SIZE; }
    public void copyWeightsFrom(AdditiveModel source) { System.arraycopy(source.weights, 0, weights, 0, SIZE); }
    public void blendWeightsFrom(AdditiveModel source, double rate) {
        if (!Double.isFinite(rate) || rate <= 0 || rate > 1) throw new IllegalArgumentException("Invalid blend rate");
        for (int i = 0; i < SIZE; i++) weights[i] += rate * (source.weights[i] - weights[i]);
    }
    public double meanEvidence() { return Arrays.stream(evidence).average().orElse(0); }

    void appendRankings(List<RankingCatalog.Factor> into, boolean exposureKnown) {
        into.add(RankingCatalog.fixed("Shared starting estimate", BoardFacts.Group.BASE.label,
                "This learned constant is added to every move. It cannot favour one direction over another on its own.",
                List.of(new RankingCatalog.Entry("Shared baseline", weights[0] * Learner.SCORE_SCALE, exposureKnown ? evidence[0] : Double.NaN)), 0));
        for (Term t : TERMS) {
            var first = BoardFacts.DEFINITIONS.get(t.first());
            var second = t.second() < 0 ? null : BoardFacts.DEFINITIONS.get(t.second());
            List<String> contexts = new ArrayList<>(); List<List<RankingCatalog.Entry>> slices = new ArrayList<>();
            for (int y = 0; y < t.width(); y++) {
                contexts.add(second == null ? "All values" : second.name() + ": " + second.describe(y / second.scale()));
                List<RankingCatalog.Entry> rows = new ArrayList<>();
                for (int x = 0; x <= first.maximum(); x++) {
                    int index = t.offset() + x * t.width() + y;
                    rows.add(new RankingCatalog.Entry(first.describe(x / first.scale()), weights[index] * Learner.SCORE_SCALE,
                            exposureKnown ? evidence[index] : Double.NaN));
                }
                slices.add(List.copyOf(rows));
            }
            into.add(new RankingCatalog.Factor(t.name(), t.group().label,
                    "Stored values for " + first.name() + (second == null ? "." : ", with " + second.name() + " held at the chosen context.")
                    + " Intermediate values use linear interpolation. This is one contribution to the full move estimate.",
                    List.copyOf(contexts), slices::get, 0, 0));
        }
    }

    private static double coordinate(double[] values, int index) {
        var d = BoardFacts.DEFINITIONS.get(index);
        return Math.max(0, Math.min(d.maximum(), values[index] * d.scale()));
    }
    /** Same interpolation is used for prediction, gradients, and explanations. */
    private double term(Term term, double[] values, double[] gradient, double multiplier) {
        return term(term, values, gradient, multiplier, weights);
    }
    private double term(Term term, double[] values, double[] gradient, double multiplier, double[] coefficients) {
        double x = coordinate(values, term.first()), y = term.second() < 0 ? 0 : coordinate(values, term.second());
        int x0 = (int) x, x1 = (int) Math.ceil(x), y0 = (int) y, y1 = (int) Math.ceil(y);
        double dx = x - x0, dy = y - y0;
        int a = term.offset() + x0 * term.width() + y0;
        int b = term.offset() + x1 * term.width() + y0;
        int c = term.offset() + x0 * term.width() + y1;
        int d = term.offset() + x1 * term.width() + y1;
        double wa = (1 - dx) * (1 - dy), wb = dx * (1 - dy), wc = (1 - dx) * dy, wd = dx * dy;
        if (gradient != null) {
            gradient[a] += multiplier * wa; gradient[b] += multiplier * wb;
            gradient[c] += multiplier * wc; gradient[d] += multiplier * wd;
        }
        return coefficients[a] * wa + coefficients[b] * wb + coefficients[c] * wc + coefficients[d] * wd;
    }
    /** Sparse interpolation weights of one action's terms (baseline first), for experimental learners. Returns the count. */
    static int sparse(BoardFacts.Action action, int[] index, double[] amount) {
        int n = 0; index[n] = 0; amount[n++] = 1;
        double[] values = action.values();
        for (Term term : TERMS) {
            double x = coordinate(values, term.first()), y = term.second() < 0 ? 0 : coordinate(values, term.second());
            int x0 = (int) x, x1 = (int) Math.ceil(x), y0 = (int) y, y1 = (int) Math.ceil(y);
            double dx = x - x0, dy = y - y0;
            index[n] = term.offset() + x0 * term.width() + y0; amount[n++] = (1 - dx) * (1 - dy);
            index[n] = term.offset() + x1 * term.width() + y0; amount[n++] = dx * (1 - dy);
            index[n] = term.offset() + x0 * term.width() + y1; amount[n++] = (1 - dx) * dy;
            index[n] = term.offset() + x1 * term.width() + y1; amount[n++] = dx * dy;
        }
        return n;
    }
    static int sparseCapacity() { return 1 + 4 * TERMS.size(); }
    private double predict(BoardFacts.Action action) {
        double value = weights[0];
        for (Term term : TERMS) value += term(term, action.values(), null, 0);
        return value;
    }
    public double[] predict(byte[] cells) {
        int mask = Board.fromCells(cells).legalMask();
        double[] result = new double[4]; Arrays.fill(result, Double.NEGATIVE_INFINITY);
        for (int a = 0; a < 4; a++) if ((mask & (1 << a)) != 0) result[a] = predict(cache.get(cells, a));
        return result;
    }
    public Evaluation explain(Board board, Direction direction) {
        if ((board.legalMask() & (1 << direction.ordinal())) == 0) throw new IllegalArgumentException("This direction does not change the board");
        BoardFacts.Action action = cache.get(board.cells(), direction.ordinal());
        List<Contribution> contributions = new ArrayList<>();
        contributions.add(new Contribution("Learned baseline", BoardFacts.Group.BASE, "Shared starting estimate", weights[0] * Learner.SCORE_SCALE));
        for (Term term : TERMS) {
            String observed = BoardFacts.describe(term.first(), action.values());
            if (term.second() >= 0) observed += " / " + BoardFacts.describe(term.second(), action.values());
            contributions.add(new Contribution(term.name(), term.group(), observed, term(term, action.values(), null, 0) * Learner.SCORE_SCALE));
        }
        return new Evaluation(direction, predict(action) * Learner.SCORE_SCALE, List.copyOf(contributions));
    }

    public double fit(byte[][] boards, int[] actions, double[] targets) {
        return fit(boards, actions, targets, 1);
    }
    public double fit(byte[][] boards, int[] actions, double[] targets, double weight) {
        if (boards.length == 0 || actions.length != boards.length || targets.length != boards.length) throw new IllegalArgumentException("Invalid training batch");
        if (!Double.isFinite(weight) || weight <= 0 || weight > 2) throw new IllegalArgumentException("Invalid learning weight");
        double[] gradient = new double[SIZE]; double loss = 0;
        for (int i = 0; i < boards.length; i++) {
            BoardFacts.Action facts = cache.get(boards[i], actions[i]);
            if (facts == null || !Double.isFinite(targets[i])) throw new IllegalArgumentException("Invalid training example");
            double error = predict(facts) - targets[i], absolute = Math.abs(error);
            loss += absolute <= LEGACY_HUBER_THRESHOLD ? error * error / 2
                    : LEGACY_HUBER_THRESHOLD * (absolute - LEGACY_HUBER_THRESHOLD / 2);
            // Normalization controls the update size as the vocabulary grows. No strategic signs are fixed.
            double delta = weight * Math.max(-LEGACY_HUBER_THRESHOLD, Math.min(LEGACY_HUBER_THRESHOLD, error))
                    / (TERMS.size() + 1) / boards.length;
            gradient[0] += delta;
            for (Term term : TERMS) term(term, facts.values(), gradient, delta);
        }
        for (int i = 0; i < SIZE; i++) weights[i] -= LEGACY_STEP_SIZE * gradient[i];
        updates++;
        return loss / boards.length;
    }

    /** Confidence-aware update used by the stable score-only learner. */
    public double fitStable(byte[][] boards, int[] actions, double[] targets) {
        if (boards.length == 0 || actions.length != boards.length || targets.length != boards.length)
            throw new IllegalArgumentException("Invalid training batch");
        double[] gradient = new double[SIZE], exposure = new double[SIZE];
        double loss = 0, normalizer = (TERMS.size() + 1.0) * boards.length;
        for (int i = 0; i < boards.length; i++) {
            BoardFacts.Action facts = cache.get(boards[i], actions[i]);
            if (facts == null || !Double.isFinite(targets[i])) throw new IllegalArgumentException("Invalid training example");
            double error = predict(facts) - targets[i], absolute = Math.abs(error);
            loss += absolute <= STABLE_HUBER_THRESHOLD ? error * error / 2
                    : STABLE_HUBER_THRESHOLD * (absolute - STABLE_HUBER_THRESHOLD / 2);
            double delta = Math.max(-STABLE_HUBER_THRESHOLD, Math.min(STABLE_HUBER_THRESHOLD, error)) / normalizer;
            double seen = 1.0 / boards.length;
            gradient[0] += delta; exposure[0] += seen;
            for (Term term : TERMS) {
                term(term, facts.values(), gradient, delta);
                term(term, facts.values(), exposure, seen);
            }
        }
        for (int i = 0; i < SIZE; i++) {
            evidence[i] += exposure[i];
            double rate = Math.max(STABLE_MINIMUM_STEP,
                    STABLE_INITIAL_STEP / Math.sqrt(1 + evidence[i] / CONFIDENCE_SCALE));
            weights[i] -= rate * gradient[i];
        }
        updates++;
        return loss / boards.length;
    }

    static double contextRate(double exposure) {
        // Replay activation is an optimizer count, not a count of independent successful games.
        return Math.max(.02, .20 / Math.sqrt(1 + exposure / 16_384));
    }

    /** Joint squared-score regression. Bound the entire batch update, never individual residuals. */
    double fitContextual(byte[][] boards, int[] actions, double[] targets, RelationalModel relations) {
        return fitContextual(boards, actions, targets, relations, null);
    }
    double fitContextual(byte[][] boards, int[] actions, double[] targets, RelationalModel relations, double[] importance) {
        return fitContextual(boards, actions, targets, relations, importance, null, null);
    }
    double fitContextual(byte[][] boards, int[] actions, double[] targets, RelationalModel relations, double[] importance,
                         PreviewModel preview, double[] residuals) {
        if (boards.length == 0 || actions.length != boards.length || targets.length != boards.length)
            throw new IllegalArgumentException("Invalid training batch");
        double[] gradient = new double[SIZE], exposure = new double[SIZE];
        Map<Long, double[]> relationalGradient = new HashMap<>();
        BoardFacts.Action[] facts = new BoardFacts.Action[boards.length];
        RelationalModel.Features[] patterns = new RelationalModel.Features[boards.length];
        PreviewModel.Features[] previews = preview == null ? null : new PreviewModel.Features[boards.length];
        double[] previewGradient = preview == null ? null : new double[PreviewModel.SIZE];
        double[] previewExposure = preview == null ? null : new double[PreviewModel.SIZE];
        double loss = 0;
        for (int i = 0; i < boards.length; i++) {
            facts[i] = cache.get(boards[i], actions[i]); patterns[i] = relations.features(boards[i], actions[i]);
            if (facts[i] == null || !Double.isFinite(targets[i])) throw new IllegalArgumentException("Invalid training example");
            double error = predict(facts[i]) + relations.predict(patterns[i]) - targets[i];
            if (preview != null) { previews[i] = preview.features(boards[i], actions[i]); error += preview.predict(previews[i]); }
            if (residuals != null) residuals[i] = -error;
            double weight = importance == null ? 1 : importance[i];
            if (!Double.isFinite(weight) || weight <= 0 || weight > 2) throw new IllegalArgumentException("Invalid replay importance");
            loss += weight * error * error / 2;
            double delta = weight * error / ((TERMS.size() + 1 + patterns[i].squaredNorm() + (preview == null ? 0 : PreviewModel.FEATURES)) * boards.length);
            double seen = weight / boards.length;
            gradient[0] += delta; exposure[0] += seen;
            for (Term term : TERMS) {
                term(term, facts[i].values(), gradient, delta);
                term(term, facts[i].values(), exposure, seen);
            }
            relations.accumulate(patterns[i], delta, seen, relationalGradient);
            if (preview != null) { PreviewModel.accumulate(previews[i], delta, previewGradient); PreviewModel.accumulate(previews[i], seen, previewExposure); }
        }
        double[] change = new double[SIZE], absoluteChange = new double[SIZE];
        for (int i = 0; i < SIZE; i++) {
            change[i] = contextRate(evidence[i] + exposure[i]) * gradient[i]; absoluteChange[i] = Math.abs(change[i]);
        }
        // Absolute parameter changes upper-bound any prediction change on these examples.
        // One shared factor preserves the direction of the aggregated correction, including rare large errors.
        double bound = 0;
        double[] previewChange = preview == null ? null : preview.changes(previewGradient, previewExposure);
        double[] absolutePreviewChange = previewChange == null ? null : Arrays.stream(previewChange).map(Math::abs).toArray();
        for (int i = 0; i < boards.length; i++) {
            double exampleBound = absoluteChange[0];
            for (Term term : TERMS) exampleBound += term(term, facts[i].values(), null, 0, absoluteChange);
            for (long key : patterns[i].keys) {
                double[] update = relationalGradient.get(key);
                exampleBound += Math.abs(relations.rate(key, update[1]) * update[0]);
            }
            if (preview != null) exampleBound += PreviewModel.dot(previews[i], absolutePreviewChange);
            bound = Math.max(bound, exampleBound);
        }
        double scale = bound > 8 ? 8 / bound : 1;
        for (int i = 0; i < SIZE; i++) { evidence[i] += exposure[i]; weights[i] -= scale * change[i]; }
        relations.apply(relationalGradient, scale); updates++;
        if (preview != null) preview.apply(previewChange, previewExposure, scale);
        return loss / boards.length;
    }

    public void write(DataOutputStream out) throws IOException { write(out, false); }
    void write(DataOutputStream out, boolean includeEvidence) throws IOException {
        out.writeInt(BoardFacts.VERSION); out.writeInt(SIZE); out.writeLong(updates);
        for (double weight : weights) out.writeDouble(weight);
        if (includeEvidence) for (double count : evidence) out.writeDouble(count);
    }
    static AdditiveModel read(DataInputStream in, BoardFacts.Cache cache) throws IOException {
        return read(in, cache, false);
    }
    static AdditiveModel read(DataInputStream in, BoardFacts.Cache cache, boolean includesEvidence) throws IOException {
        if (in.readInt() != BoardFacts.VERSION || in.readInt() != SIZE) throw new IOException("Unsupported vocabulary version");
        AdditiveModel model = new AdditiveModel(cache); model.updates = in.readLong();
        if (model.updates < 0) throw new IOException("Invalid additive update count");
        for (int i = 0; i < SIZE; i++) {
            model.weights[i] = in.readDouble();
            if (!Double.isFinite(model.weights[i])) throw new IOException("Invalid additive weights");
        }
        if (includesEvidence) for (int i = 0; i < SIZE; i++) {
            model.evidence[i] = in.readDouble();
            if (!Double.isFinite(model.evidence[i]) || model.evidence[i] < 0)
                throw new IOException("Invalid additive evidence counts");
        }
        return model;
    }
}
