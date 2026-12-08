# Version 12: relative relationships and a bounded preview

Start a new **Interpretable ranking** run in an empty folder. Existing checkpoints retain their original model when resumed. New v12 checkpoints use format 12; old model payloads are still saved in format 11. Earlier application builds cannot load v12.

## What is ranked

The board scorer is a sum of learned lookup-table contributions. Every coefficient starts at zero. Tables contain observations, not predetermined strategies.

| Table | Observation and counting convention |
| --- | --- |
| Relative position | Per tile: distance in doubling stages below the board maximum, exact count of tiles of this value, and interior/edge/corner |
| Relative neighbours | Per tile and adjacent in-board cell: signed stage difference or empty; each occupied pair is described from both tiles |
| Neighbour arrangement | Per tile: complete four-neighbour ring, including empties and borders, relative role and equal-tile count |
| Equal-tile access | Each unordered equal pair once: relative role, alignment, distance and intervening occupied cells |
| Lines | Each row and column: four relative tile sizes/empties, and outer versus inner line |
| Squares | Each 2×2 square: relative values/empties and corner/edge/central position |
| Space and mobility | Joint empty-cell count and number of available directions before spawning |
| Absolute stage | One coarse context term for the maximum tile, grouped in four-exponent ranges; individual relationship patterns do not have separate absolute-size copies |

Rotations/reflections share ring and square entries; lines share reversal and both axes. All relationship entries share absolute scale. Equal-largest tiles are counted explicitly; neither is assumed to be the unique maximum.

Three first-move transition terms supplement the board scorer: space created jointly with space remaining after spawn; the actual slide's score gain in powers-of-two intervals; and immediate game-over probability. They all have learned weights. There is no fixed immediate-score bonus or terminal penalty. Risk values are restricted to the reachable 0%, 10%, 90% and 100% under the game's spawn rules.

## How the preview avoids counting a board twice

For each legal first slide, the player examines legal second slides without an intervening spawn. Let B1 and B2 be the shared board scorer's values after the first and a candidate second slide, and T the first-slide transition contribution:

```
candidate = B1 + T + trust × (B2 − B1)
          = T + (1 − trust) × B1 + trust × B2
```

The selected continuation maximizes this combined estimate. T is the same for all continuations of this first move. Equal candidate estimates use the raw board difference as a secondary criterion; first-move estimate ties still use the existing random legal tie breaker. No continuation is committed for the real next turn: the actual spawned board is evaluated afresh.

Trust starts at zero and stays between zero and one. It is learned for the context of remaining spaces, the sign of the board difference, and gap-exposure bins of 1/16. Gap exposure counts the union of empty cells between pairs that would merge on the hypothetical second slide. It is the probability of occupying a planned gap, not the probability of destroying the entire plan. All tile sizes are included, including cases where a spawned tile can itself merge. The coefficient learns how informative occupancy is.

The board part of the estimate stays between B1 and the selected B2. An unchanged contribution cancels from the preview. Both parts use the same weights and one residual from the real move's score-based target. The imagined merge receives no reward and is never added to replay as a played move.

The trust gradient uses the selected continuation and is normalized separately from the board gradient, preventing large board differences from freezing all board-table learning. One final scale bounds the batch change across all first/second candidates. Trust is projected back into [0,1]. A candidate switch is included in the change bound. These are optimizer controls, not prescribed board preferences.

## Explanations and learning

Simulation explains a current-board reference, first-slide changes, transition terms, and preview changes. The current reference is identical for every candidate move and is counted once. The listed contributions add to the actual estimate. Changed-pattern descriptions show up to three entries per family with the largest contributions; the family number includes all entries. Unchanged contributions cancel. The factor browser exposes every stored coefficient and a separate percentage table for trust.

V11's recent/lifetime replay, direct event moves, preparation sequences, exploration boundaries, warmup and NONE/LIGHT/LATE groups remain in use. The model is frozen during each game. Updates use actual transitions after the game and the existing delayed estimator schedule. There are no new complete-game return targets. Learned board contributions and trust are saved with their update exposures, optimizer progress, delayed estimator, replay, RNGs and histories.

## Cost and verification

At most four first slides and sixteen second slides are considered; no recursive search or spawn permutation tree is built. Legality is computed in one scan; immediate terminal risk requires at most the two possible spawned values when only one empty cell remains. Caches contain observations, never learned predictions, and have fixed limits. Delayed tables copy changed entries between synchronizations. The sparse table has a two-million-entry limit: existing entries continue learning at capacity, while new patterns stop being inserted; entries are not silently evicted.

Regression checks cover geometric and scale sharing, tied maxima, fast legality versus the game engine, analytic terminal risk versus exact spawn enumeration, preview bounds, cancellation of a shared constant, faithful explanations, learning from terminal rewards, unchanged frozen state, neutral random starting play, and exact save/resume. Historical model checks remain enabled.

The fixed-work benchmark used 1,203 cached board decisions on the same 401-board list. Two measurements were v11 17.3 / 19.1 ms and a populated v12 numerical fixture 20.5 / 18.8 ms (ratios 1.19× / 0.98×), illustrating timing noise at this scale. After clearing observation caches, one pass over 401 boards took 47.0 ms for v11 and 19.5 ms for v12. These are small inference checks, not full training-throughput estimates, and the numerical fixture is not a trained model. No playing-strength advantage has been established. Long training and changes in board distribution can alter throughput.

This version is ready for a fresh user training run. The first results should be assessed through frozen evaluation scores, score accuracy, relative-factor differences, and preview trust. The implementation does not claim to solve the earlier learning plateau.

## Opt-in contextual-neighbour experiment

The analysis harness `tools/analysis/ContextualNeighbourExperiment.java` can fork v12 into an experimental vocabulary. Normal new runs and resumes keep their existing vocabulary. The experiment gives only the simple relative-neighbour family eight independent contexts: 0, 1–2, 3–5 or 6+ spaces after one spawn, crossed with at most two or at least three legal directions before spawn. Preview contexts describe the same hypothetical boards already used by v12; no extra search is added.

A fork copies each original neighbour weight and optimizer exposure into every context, including the delayed estimator's own weights. Initial predictions are identical. During learning, each occurrence still contributes once, but updates affect its context-specific coefficient. Other families remain shared, so this does not eliminate all interference. It adds stored entries and can reduce statistical sharing; performance and score improvement must be measured.

The experimental method label identifies contextual neighbours, and exact stored factor descriptions include their space/mobility context. Candidate models use internal relative-vocabulary version 2 within the version-12 checkpoint container. Updated code loads both vocabularies; older builds reject the new vocabulary. Online and delayed vocabularies must match. The application default still writes vocabulary 1 and preserves v12 behavior.

The [predeclared experiment](analysis/2026-09-06-contextual-neighbours-plan.md) defines the sole candidate, training/evaluation budgets and advancement criteria. Experimental checkpoints belong in their separate run folders until the comparison supports a broader trial.

The [completed comparison](analysis/2026-09-06-contextual-neighbours-results.md) reduced terminal overprediction but did not establish a score improvement after 500 games per arm. The candidate remains experimental; v12 remains the default.
