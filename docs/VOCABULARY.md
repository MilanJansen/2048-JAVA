# Interpretable ranking vocabulary

The base vocabulary, version 2, is implemented in `learning.BoardFacts` and remains intact. Version-6 and later learners additionally use `learning.RelationalModel`. Version 8 adds the independent `learning.PreviewModel` vocabulary below. A fact describes the board or candidate move; its learned contribution estimates remaining game points, including this move. Selecting a measurement does not assign it a positive or negative reward.

## Lightweight preview in version 8

For each first action, inspect its deterministic after-slide board and each of four possible second slides, omitting the intervening tile. The same 40 observations enter prediction, joint learning, and explanations. Each observation has a learned linear-interpolated curve with 17 knots (680 parameters per estimator); all new parameters start at zero. A 4,096-board cache shares deterministic facts between the online and delayed estimators. No preview calls the full evaluator recursively.

Each possible second direction supplies:

| Observation | Meaning |
| --- | --- |
| Move available | Whether existing tiles move under this hypothetical slide |
| Largest merge | Largest hypothetical merge exponent, capped at 16 for this compact feature |
| Merge points | Hypothetical second-slide score gain, log2(1 + points), capped at 20 |
| Empty cells | Change from the original board across both slides |
| Equal neighbours | Change in orthogonally adjacent equal nonempty pairs across both slides |
| One-stage neighbours | Change in adjacent nonempty pairs one doubling apart |
| Largest-tile borders | Maximum number of borders touched by any tied largest tile after both slides |
| Merge-gap exposure | Probability that the intervening spawn occupies the union of empty gaps inside planned pairs of tiles worth at least 8 |
| Merge size with gap exposure | Largest merge exponent / 16 multiplied by gap exposure; the valuation of this interaction is learned |
| Neighbour differences | Change in summed absolute stage differences for adjacent nonempty tiles, clipped to [-128, 128] |

Gap exposure is exact for the stated occupancy event: count distinct relevant squares and divide by all empty squares after the first slide. Both possible spawned values contribute. It is **not** a probability that all merges disappear, the game ends, or a fixed number of score points is lost. Pairs of 2s and 4s are excluded from this specific measure because a spawned equal tile can participate in a different merge; existing spawn-aware next-merge facts still cover them. No addition of overlapping probabilities is performed. Detailed cascade probabilities are not added.

All second-slide observations are explicitly conditional. They do not fabricate an observed move, score, or successor board. The player executes only the real first move and reconsiders after the actual spawn. End-of-game estimates have no programmed ceiling in v8's default configuration. Learned contributions remain capable of being inaccurate.

Coordinates are `r1c1` (top-left) through `r4c4` (bottom-right). The primary snapshot is **after the candidate slide and merges, before the random tile appears**. A “next-slide” fact applies to this snapshot and is conditional on that snapshot. Facts explicitly labelled “after spawn” account for every possible new tile, weighted by the game rules.

| Vocabulary | Implemented measurements |
| --- | --- |
| Immediate points | Official points earned by the candidate slide, represented by a learned curve starting at zero. There is no fixed contribution from these points during action selection. |
| Empty cells | Total empty cells; number of orthogonally adjacent empty cells around each occupied cell. An empty cell itself has a distinct category for the latter. |
| Available moves | Number and exact set of directions that change the pre-spawn snapshot. The set is a categorical table, not a directional preference. |
| Merge opportunities | Actual merge count and points for each possible next slide on the pre-spawn snapshot. Counts come from the movement engine, so overlapping pairs and direction-sensitive merges follow the rules. |
| Equal-tile separation | Number of equal-valued pairs sharing a row/column, grouped by zero, one or two intervening occupied cells; nearest such separation from each occupied cell. Empty gaps do not count as blockers. An equal tile elsewhere and no equal tile are separate categories. |
| Neighbour values | Signed difference in tile exponents across each orthogonal cell pair, read toward the right/down. A pair containing an empty cell is a separate category. |
| Tile positions | Exact tile exponent at each of the 16 cells. Labels identify corner, edge or interior locations; each position learns independently. |
| Tile counts | Number of tiles of each supported value, from 2 through 2^62. No tile value earns a separate reward. |
| Merge results | Number of merges made by the candidate move; resulting exponent at each merge destination. “No merge here” means no newly merged tile landed there, not that the cell is empty. |
| Tile movement | Number of source tiles changing cell; total Manhattan distance travelled; number remaining in their original cell. Both members of a merged pair are tracked individually. A stationary participant can still merge. |
| Row and column arrangement | Counts of increasing/decreasing comparisons and changes between increasing/decreasing along each line. Empty cells are skipped. Equal comparisons do not add a sign or reset the previous nonzero sign. |
| Space distribution | Empty-cell count per row and column, including fully empty lines; number of empty cells lying between the first and last occupied cell in each line. |
| Effects of the next tile | Mean/minimum/maximum available direction count, probability of game over, availability probability for each direction, mean merge count, probability of at least one merge, and mean immediate next-slide points for each direction, after the spawn. |

The “chance of at least one merge” does not claim a particular original pair survives: a new tile may create a different merge. No feature claims that a multi-move sequence is guaranteed or that a tile is permanently trapped.

## Contextual relationships

These are independently learned two-dimensional tables. The contribution of a relationship is displayed as one reason, so its meaning is not incorrectly assigned to either component alone.

| Relationship | Inputs |
| --- | --- |
| Space with available moves | Total empty cells × available direction count, before spawning. |
| Tile position with equal-tile separation | Tile exponent × nearest equal-tile separation, at each of the 16 positions. |
| Merge opportunities with next-tile effects | Merge count for a direction before spawning × probability of at least one merge in that direction after spawning. |

For the nearest-equal-tile table, an empty source cell shares the “no equal tile” coordinate, while its tile-value coordinate is zero and its observation is labelled “cell empty.” Separation measurements do not encode the exact values of intervening tiles; the positions and neighbour measurements provide other views of that information. This is a finite, additive representation, not a complete table of every board configuration.

## Additional relational tables in version 6

These eight sparse table families add context to the original curves. Unseen entries have value zero. Keys encode exact categories; they are not hashed into colliding weight buckets. Tile exponents through 62 and signed neighbour differences from -61 through +61 are represented. All eight families share weights under rotations and reflections; rows and columns share line tables. No direction or particular corner is preferred by these tables. The complete model still includes the older, independently learned position-specific curves, so its entire prediction need not be symmetric.

| Family | Joint observations |
| --- | --- |
| Relative value and borders | Stages below the board's largest tile × number of touched borders (0 interior, 1 edge, 2 corner). Every tied largest tile has gap zero. |
| Absolute value and borders | Tile exponent × number of touched borders. This complements relative size without conflating a 2 with a 512. |
| Local neighbour pattern | Relative size × complete cyclic pattern of the four orthogonal neighbours. Each neighbour is empty, a border, or its signed stage difference from the centre tile. Canonical rotations/reflections preserve relative geometry. |
| Position change | Source tile's relative size × borders before × borders after × merge participation × cells travelled. Zero movement and zero borders are ordinary categories. |
| Neighbour change | Source tile's relative size × borders before/after × merge participation × signed neighbour stage difference × its count before/after. Empty neighbours have a separate category. Both lost and gained relations are included, as are unchanged relations that are present. There is no special coefficient for a difference of one stage. |
| Absolute line pattern | All four tile exponents in their actual order, including empty cells, × outer/inner line. A sequence and its reversal share an entry. |
| Relative line pattern | All four gaps below the board maximum, with a separate empty category, × outer/inner line. This shares ordering experience across tile scales. |
| Two-by-two pattern | All four tile exponents with their geometry × corner/edge/central block location. Canonical rotations/reflections share an entry. |

An occupied tile activates both value/border families and one local neighbourhood entry. Each source tile activates its movement entry and an entry for each neighbour category present before or after the move. Each line and two-by-two block activates its pattern entry. Repeated occurrences add repeated contributions, and training accounts for those multiplicities.

After a merge, neighbour differences are measured relative to the resulting merged value. Both participating source tiles have their own movement/neighbour-change records. The resulting tile's value/location/local-pattern contribution is counted once. Explanations attach it to the participant with the lowest original cell index, explicitly telling the other participant where it was counted. This presentation choice does not change the prediction or training features.

For example, a fact can say: **512, largest; corner → edge; neighbours one stage lower: 1 → 0**. It describes what happened, without calling it bad. Its learned contribution may favour or oppose the move. Different relationships can disagree, and the sum determines the action preference.

The original unfinished `Position`/`PositionRanking` code explicitly represented border counts, neighbouring stage differences and start/end positions, with an unfinished plan to condition them on relative block size. The runnable prototype replaced those accumulation classes. Earlier versions retained some concepts in separate curves but omitted their complete per-tile transition context. Version 6 restores that context as learned features; it does not restore the three-move search or unfinished point-accumulation code.

The tables are bounded at four million learned entries per estimator. At the limit, existing entries still update and unseen entries remain zero; entries are never evicted or silently aliased. The finite patterns do not represent every possible interaction across the entire board. Adding facts makes a relationship expressible, not necessarily learned or correct.

## Learned curves and explanations

Integer counts, tile exponents and categories use their corresponding table entries. Fractional counts interpolate between integer entries; probabilities interpolate on a 10-percentage-point grid. Immediate and next-slide score measurements use log2(1 + points) as their coordinates and are displayed as points. These encodings affect the model representation, not the official score reward.

Every curve, interaction and shared baseline starts at zero. All initial legal action values therefore tie, and selection is uniform random. The learner can assign positive, negative or context-dependent contributions. It learns from repeated score-target updates, replay and legal exploration; there are no manually supplied labels for a “good” board. Score increases remain the sole reward signal.

An explanation compares two legal moves. A supporting contribution increases the first move's estimated score relative to the second; an opposing contribution decreases it. All contributions add up to the complete estimated advantage. The observations and numerical contributions come from the exact feature vector used to predict that action.

Version 7 also displays **Known end-of-game bound**. When every possible new tile ends the game, this explicit rule correction bounds the action estimate between zero and its immediate points. It is not a learned strategy preference. The correction is zero for uncertain outcomes and preserves zero initialization even when a final move would merge tiles. It is included in the next-tile-effects group in the learning overview.

Explanations report learned preferences. Correlated properties can share credit; a counterintuitive single contribution is not hidden or rewritten into a familiar strategy story. Tied highest estimates are labelled tied and their random selection is explicit. A frozen simulation does not update weights or use exploratory moves, but it still chooses randomly among tied best estimates. Inspecting an explanation does not reroll the upcoming move.

## Learning overview

At evaluation milestones, four fixed example boards are recorded. Their scores and grouped contributions can be compared across training. These examples never enter replay or supply rewards. The graph shows how predictions change on identical inputs; it is separate from the graph of measured game scores.

The grouped values are available in `learning-insights.csv`. Detailed explanations for a saved checkpoint are available in Simulation or through the `explain` command. Historical neural checkpoints retain numeric action estimates, but do not gain invented named explanations.
