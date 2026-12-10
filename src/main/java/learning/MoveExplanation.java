package learning;

import game.*;
import java.util.*;

/** Exact contrasts of the same additive terms used to select actions. No post-hoc strategy stories. */
public final class MoveExplanation {
    public record Reason(String name, BoardFacts.Group group, String chosenFact, String alternativeFact, double advantage,
                         double chosenPoints, double alternativePoints) {}
    public record Comparison(Direction chosen, Direction alternative, double chosenEstimate, double alternativeEstimate, List<Reason> reasons) {
        public double advantage() { return chosenEstimate - alternativeEstimate; }
        public String verdict() {
            if (advantage() == 0) return chosen + " and " + alternative + " have tied estimates. No learned preference separates these two moves.";
            return String.format(Locale.ROOT, "%s is estimated %,.1f points %s %s (%s in this comparison).", chosen,
                    Math.abs(advantage()), advantage() > 0 ? "above" : "below", alternative, advantage() > 0 ? "better" : "worse");
        }
        public String narrative() {
            StringBuilder text = new StringBuilder(verdict());
            reasons.stream().filter(r -> r.advantage() > 1e-7).max(Comparator.comparingDouble(Reason::advantage))
                    .ifPresent(r -> text.append("\nSupporting: ").append(sentence(r)));
            reasons.stream().filter(r -> r.advantage() < -1e-7).min(Comparator.comparingDouble(Reason::advantage))
                    .ifPresent(r -> text.append("\nOpposing: ").append(sentence(r)));
            return text.toString();
        }
        private String sentence(Reason r) {
            return String.format(Locale.ROOT, "%s. %s: %s; %s: %s. Model contribution: %+.1f points.",
                    r.name(), chosen, r.chosenFact(), alternative, r.alternativeFact(), r.advantage());
        }
    }
    private MoveExplanation() {}
    public static int alternative(Learner learner, Board board, int selected) {
        int mask = board.legalMask() & ~(1 << selected);
        if (mask == 0) return -1;
        double[] values = learner.predictions(board); int best = -1;
        for (int a = 0; a < 4; a++) if ((mask & (1 << a)) != 0 && (best < 0 || values[a] > values[best])) best = a;
        return best;
    }
    public static Comparison compare(Learner learner, Board board, Direction chosen, Direction alternative) {
        if (chosen == alternative) throw new IllegalArgumentException("Choose two different directions");
        var a = learner.explain(board, chosen); var b = learner.explain(board, alternative);
        List<Reason> reasons = new ArrayList<>();
        for (int i = 0; i < a.contributions().size(); i++) {
            var x = a.contributions().get(i); var y = b.contributions().get(i);
            reasons.add(new Reason(x.name(), x.group(), x.observation(), y.observation(), x.points() - y.points(),
                    x.points(), y.points()));
        }
        reasons.sort(Comparator.comparingDouble((Reason r) -> Math.abs(r.advantage())).reversed());
        return new Comparison(chosen, alternative, a.points(), b.points(), List.copyOf(reasons));
    }
}
