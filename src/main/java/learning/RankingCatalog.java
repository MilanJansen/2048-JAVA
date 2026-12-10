package learning;

import java.util.*;
import java.util.function.IntFunction;
import java.util.function.Supplier;

/** Detached, read-only views of actual coefficients. No game simulation or model fitting. */
public record RankingCatalog(String method, List<Factor> factors) {
    public record Entry(Supplier<String> description, double points, double exposure) {
        public Entry(String description, double points, double exposure) { this(() -> description, points, exposure); }
        public String condition() { return description.get(); }
    }
    public record Factor(String name, String group, String explanation, List<String> contexts,
                         IntFunction<List<Entry>> entries, int initialContext, int initialReference, String unit) {
        public Factor(String name,String group,String explanation,List<String> contexts,IntFunction<List<Entry>> entries,int initialContext,int initialReference) {
            this(name,group,explanation,contexts,entries,initialContext,initialReference,"model points");
        }
        @Override public String toString() { return name; }
    }
    static Factor fixed(String name, String group, String explanation, List<Entry> entries, int reference) {
        List<Entry> frozen = List.copyOf(entries);
        return new Factor(name, group, explanation, List.of("All values"), ignored -> frozen, 0, reference);
    }
    public static final String GUIDE = "The player scores every legal move by adding learned contributions for the resulting tiles, "
            + "movement, neighbours and conditional next-move preview. It chooses a highest estimate; training can also explore. "
            + "The only reward is the official score earned. Replay revisits real moves and selected sequences. "
            + "A correction can change several shared factors, so a single factor is only part of a move's ranking.";
    public static final String RELATIVE_GUIDE = "V12 shares relative tile relationships across rotations, reflections and tile sizes. "
            + "Position includes the count of equal-value tiles; space created is combined with space remaining. "
            + "The same board scorer evaluates the current board, the first slide and possible second slides. "
            + "Explanations show the current reference plus changes; the reference is counted once. "
            + "One selected second slide contributes only its board-value difference, multiplied by learned trust between 0 and 100%. "
            + "The intervening spawn is omitted, so gap occupancy is a conditional-plan observation, not a failure probability. "
            + "All weights and trust begin at zero. Actual score is the only reward; imagined slides never enter replay as played moves. "
            + "V11's exploration groups and direct event replay are retained. There are no complete-game return targets or fixed terminal penalties.";
    public static final String SIZED_GUIDE = "V13 shares relative relationships across tile sizes. Each tile or pattern contributes a learned base plus a learned size coefficient times its largest involved tile / 256. "
            + "These are two numbers per relationship, not separate entries for each tile value. Interior position and sorted arrangements are fixed references; combination adjustments can be positive or negative. "
            + "Neighbour pairs are counted once. Reference conventions make contributions readable, but overlapping families are not independent causal strategy values. "
            + "The preview adds only a learned fraction of the second board's difference. Exact one-spawn checks distinguish an illegal next slide from disruption of an original planned merge; impossible continuations are excluded. "
            + "Trust is learned and is not a probability. Base and size effects are separate rows in move explanations. All weights start at zero; official score is the only reward. "
            + "Imagined slides are never stored as played experience. Existing exploration and event replay remain in use. Start a new run for v13; resumed models retain their saved algorithm.";
    public static final String ONLINE_GUIDE = "V14 scores every legal move by adding two kinds of learned values: named board facts (empty cells, available directions, "
            + "next-slide merges and points, the chance each direction stays open after the new tile, tile value per cell, rows that rise or fall), exact-value patterns "
            + "for every row, column and 2x2 block. (V14 runs saved before 10 Dec 2026 also have the next-move preview.) After every real move it nudges that move's value toward the points it earned plus "
            + "the best value available on the next board (zero when the game ends). Each value has its own step size, which shrinks once its corrections start "
            + "cancelling out, so settled knowledge is protected while new situations still learn quickly. There is no replay, delayed copy or deliberate exploration; "
            + "new tiles already vary every game. All values start at zero (random play) and the official score is the only reward.";
    public static final String UNITS = "Model points express a learned preference. Positive differences favour the selected value over the reference "
            + "within this factor. They do not measure extra points earned in real games. Other factors also contribute, and current score estimates can be inflated.";
    public static final String EXPOSURE = "Update exposure includes repeated replay and fractional updates. It is not a count of independent games or confidence in a strategy. "
            + "For combined factors, the smallest component exposure is shown. Zero exposure means no recorded update support; it does not establish that the value is neutral.";
    public RankingCatalog { factors = List.copyOf(factors); }
}
