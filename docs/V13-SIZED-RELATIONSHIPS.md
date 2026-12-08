# V13: relative relationships with actual size and combination adjustments

Choose **Start new run**, **Interpretable ranking**, and a new empty folder. Restart an already-open application to load the updated code. Resuming a trained model continues its saved version; V13 does not import or rewrite earlier knowledge.

## Shared relationships and numeric size

For each tile or local pattern:

`contribution = base + sizeCoefficient × largestInvolvedTile / 256`

Both coefficients are learned and start at zero. The factor key describes relative relationships, never an individual absolute tile value. The numeric input supplies the exact size. A position uses its tile; a pair uses its larger tile; a ring includes the centre and its neighbours; a line or square uses its largest tile. Negative size coefficients are permitted. Rotation/reflection sharing and equal-tile counts remain available. Neighbour relationships retain space/mobility context from the contextual-neighbour experiment.

The largest board tile is also supplied as one exact numeric input, replacing the coarse absolute-stage table. Actual first-slide points use one numeric input and a learned coefficient instead of gain buckets. These are observations, not extra rewards. The fixed 256 unit conversion is applied consistently to predictions, derivatives and update bounds; actual score rewards and replay targets keep their existing units and objective.

The size-dependent component is linear within each relationship/context. This is a modelling assumption, not proof that all whole-game returns scale linearly: future spawns still have fixed values 2/4. Different patterns and learned base effects can contribute differently at different scales.

## Basic terms and combinations

- Each occupied adjacent pair appears once in the basic neighbour family, oriented by its larger tile. A tile–empty-cell relationship appears once from the occupied tile. Borders enter positions and patterns.
- Tile position uses interior as its fixed zero reference. Edge/corner terms retain relative role and equal-value count.
- Pair-position combinations add an adjustment beyond individual positions and the basic neighbour relationship. Both tiles interior is the fixed zero reference.
- Larger neighbour rings, lines and squares describe arrangement adjustments. The sorted arrangement of the same contents is a fixed zero reference, canonicalized with the same symmetries. Reference coefficients are omitted and cannot drift during updates. Ring contents include border observations; the centre role/count is retained.
- Separated equal-pair access excludes adjacent pairs already described by the neighbour family.

References are accounting conventions, not preferred arrangements or fixed strategy bonuses. All initial predictions are zero. Joint training may learn positive or negative differences from a reference. These conventions remove specific duplication and make explanations clearer, but do not make all overlapping families statistically independent or uniquely causal. Read their combined effects on the actual board.

## Spawn-aware lightweight preview

The ranking remains `B1 + T + trust × (B2 − B1)`. The second board is a hypothetical slide without spawning, and the player reevaluates after the real spawn. Imagined actions never become recorded experience.

For each first-slide board, the preview inspects the possible next tile locations and the 90% two / 10% four distribution. It computes:

1. Probability that each next direction becomes illegal.
2. Probability that at least one intended pair of original tiles no longer merges together. This includes a new matching tile stealing a merge, even if it lands outside an intervening gap.

The checks use legality masks and inspect only the changed row/column for pair disruption. They do not rank spawn branches, recursively search, draw random numbers or manufacture rewards. Directions impossible after every spawn are removed. For possible continuations, slide and pair-disruption probabilities are supplied separately to the learned trust table, alongside space remaining and the sign of the board difference. Probabilities use 16 equal-width buckets plus exact zero; learned trust is not itself a probability. Legacy merge-gap occupancy remains explanatory information, not a mislabeled failure probability.

This checks legality and planned pair preservation, not the probability that the complete imagined board is reproduced. Other effects of spawning still make this an approximate preview.

## Human overview and persistence

**Learned factors** separates base contributions from size coefficients, with units for the multiplier. **Simulation explanations** calculate their actual board and preview effects separately. Combination labels identify their reference. All displayed contribution rows sum to the complete prediction. Exported ranking reports explain these conventions.

Format 13 / relative vocabulary 3 stores every base and size coefficient, optimizer exposure, trust table, delayed estimator, replay and RNG state. Old relative vocabularies retain their original extraction, preview and format-12 persistence. Earlier learners retain their prior code paths. New V13 runs start from zero.

## Regression validation and performance scope

`./run.ps1 test`: **122,979 checks passed**. New regression coverage includes shared size keys, positive/negative scaling, fixed references, single counting of physical pairs, rotation/reflection sharing, exact one-spawn risks compared against independent game-engine traces, impossible-preview rejection, constant-value cancellation, neutral initialization, full explanation sums, bounded weighted updates, target copying, persistence and deterministic numerical continuation. The existing suite checks random-equivalent starting play over 200 games, resumed training, UI rendering and save/stop behaviour.

No training-strength comparison or performance experiment was run for this version. Those tests are left to the user. Size inputs add bounded arithmetic and coefficients per existing pattern; spawn checks are bounded to one tile and do not introduce a deeper search tree. Cache limits and replay capacities are unchanged. Runtime and playing strength remain to be measured.
