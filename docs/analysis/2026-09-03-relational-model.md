# Restoring tile context without strategy rewards

The version-6 implementation adds the original design's per-tile perspective to the runnable learner. It improves measured scores and shows some increased corner retention, but it has not established a reliable corner/ordered-neighbour strategy. Remaining-score calibration is still a material limitation.

## What happened to the original work

The original `machine_learning/models/game/Position.java` represented empty neighbours, borders and signed neighbour stage differences. `MoveRanking.java` paired start/end position rankings and included `relativeBlockSize`, with a TODO to condition those rankings on relative size. `PositionRanking.java` had unfinished accumulation logic, including a TODO that stage height was not yet used. `RankingController.java` had the unfinished three-move path selection.

The earlier prototype replaced that executable ranking code. It retained concepts such as spaces, positions, signed neighbour differences and tile separation, but reduced much of their context to separate additive curves. The original per-tile before/after relationships and relative-size context were not fully carried over. The original sources remain in Git history.

This distinction matters: observing each fact separately does not give an additive model a direct parameter for their combination. A neighbour difference of one stage beside the largest tile can have a different meaning from the same difference beside a small tile, especially when the move changes their positions. The limitation was the representation, not an assertion that humans cannot understand the game's rules.

## Implemented changes

- All existing base measurements remain, including exact tile positions and next-spawn measurements.
- Eight additional sparse table families encode relative/absolute tile size with borders, complete local neighbour patterns, per-tile border/movement changes, per-tile neighbour-count changes at each signed stage difference, absolute/relative four-cell line patterns, and two-by-two patterns.
- Rotations and reflections share the new relationship entries. Existing position-specific base curves still learn independently.
- Every contribution starts at zero. Actual score increases remain the only reward; corner retention, neighbour retention and the audit measurements never enter the reward or training targets.
- The joint optimizer combines squared score errors before bounding the whole update. It replaces version 5's per-example clipping for new runs. Rates decay more slowly with replay activation counts and have a higher nonzero floor. The delayed estimator is copied every 128 updates.
- Explanations follow the same original tile across both candidate moves. A merged result is counted once, with explicit cross-references for the other participant. Selecting a reason reveals its complete observations in the simulation panel.
- Checkpoint format 6 saves the new tables and their activation counts. Supported older checkpoints keep their original predictions, optimizer, replay and RNGs when loaded and resumed. New runs start from zero; existing models are not converted.

For example, the model can now explicitly observe:

> 512, largest tile; corner → edge; neighbours one stage lower: 1 → 0.

That sentence is a neutral observation. The learned parameter determines whether it supports or opposes the move. The explanation does not rewrite an inconvenient learned sign into a familiar human strategy.

Full definitions and update settings are in [VOCABULARY.md](../VOCABULARY.md) and [DESIGN.md](../DESIGN.md).

## Frozen evaluations

Two independent fresh training roots, 42 and 43, were trained for 1,000 games. Seed 42 was then resumed for another 1,000 games. Training used ordinary score feedback and the normal exploration schedule; saved review details were disabled. Evaluation intervals were 250 games with 100 fixed validation games. None of the specific illustrative boards supplied training examples.

The table below uses another common evaluation root, **20260915**, with 200 frozen games per checkpoint. Margins are approximate 95% intervals for each mean, not guarantees about future runs.

| Model | Training games | Mean score ± margin | Games below 5,000 | Games reaching 2048 |
| --- | ---: | ---: | ---: | ---: |
| User's version 5 | 20,000 | 12,532 ± 730 | 10/200 | 13/200 |
| Version 6, seed 42 | 1,000 | 13,876 ± 854 | 5/200 | 23/200 |
| Version 6, seed 43 | 1,000 | 13,932 ± 822 | 5/200 | 26/200 |
| Version 6, seed 42 | 2,000 | 15,344 ± 940 | 4/200 | 37/200 |

The score increase is encouraging, but these are only two training seeds, with one longer continuation. The feature tables, optimizer and target-copy schedule changed together. This experiment does not isolate which change caused the improvement, or establish that a plateau cannot recur. The common assessment root should now be treated as development data for any further tuning.

## Did it learn the proposed relationships?

The audit observes positions with a **unique largest tile of at least 256**. It checks every legal candidate slide to determine whether retaining the corner or retaining the existing count of equal/one-stage neighbours was possible. Counts are descriptive measurements of encountered positions, not independent statistical trials. Each policy visits different boards.

| Model | Largest tile in a corner | Dislodges it when retention is possible | Loses a close neighbour when retaining the count is possible |
| --- | ---: | ---: | ---: |
| User's v5, 20,000 games | 14.23% | 25.54% | 10.10% |
| v6 seed 42, 1,000 games | 12.60% | 18.75% | 14.36% |
| v6 seed 43, 1,000 games | 13.02% | 19.05% | 13.10% |
| v6 seed 42, 2,000 games | 18.95% | 14.22% | 11.37% |

The longer run keeps a corner-held largest tile more often and has it in a corner more often overall. Neighbour retention improved during that continuation but remains worse than the user's old model on this measure. Neither count proves that each retained or broken relationship was the correct decision. This is partial progress, not a completed discovery of the human strategy.

On the fixed illustrative board:

```text
512 256 64 4
 32  16  8 4
  2   4  0 2
  0   2  0 0
```

The seed-42 game-2,000 model estimates UP 844.8 points above DOWN. UP preserves the 512 in the corner and its adjacent 256; DOWN moves the 512 to an edge and loses that one-stage neighbour. The new tile-value/border contrast contributes +11.57 points, its position-change contrast +5.03, and its resulting local-neighbour pattern +0.93. However, the combined neighbour-change contrast contributes **-11.06**, favouring DOWN. Larger contributions elsewhere, including spawn-direction availability, explain most of the total difference. Claiming it chose UP *because it understood the corner strategy* would overstate the evidence.

## Remaining calibration problem

The synthetic regression check confirms that one large downward score error can outweigh 31 small upward errors; the old per-example cap could reverse that correction. This fixes that mechanism, not all value-estimation errors.

| Model | Mean opening estimate | Actual frozen mean score | Mean estimate on actions guaranteed to end the game | Exact remaining reward on those actions |
| --- | ---: | ---: | ---: | ---: |
| v5, 20,000 games | 88,931 | 12,532 | 69,667 (26 actions) | 6.62 |
| v6 seed 42, 1,000 games | 9,009 | 13,876 | 4,176 (71 actions) | 4.85 |
| v6 seed 43, 1,000 games | 9,155 | 13,932 | 4,130 (58 actions) | 5.31 |
| v6 seed 42, 2,000 games | 21,385 | 15,344 | 6,989 (63 actions) | 4.95 |

For the guaranteed-terminal subset, **every possible spawn** after the candidate slide ends the game. The high estimates therefore cannot be explained by a chance of surviving that move. Their continuing error means absolute point estimates must not be treated as reliable forecasts. The next investigation should isolate how these rare terminal constraints compete with the shared, bootstrapped value estimates. Adding another manually rewarded corner rule would not address this error.

## Verification and artifacts

`run.ps1 test` passed **69,761 assertions**. New checks cover tile identity, corner-to-edge movement, neighbour loss/preservation, merges, tied largest tiles, rotational/reflection sharing over 100 board positions, neutral initialization, signed learning, the residual-direction regression, explanation sums, sparse serialization and exact version-5 continuation after resaving in a version-6 container. Existing checks still cover random-equivalent fresh play, real training, one disappointing outcome after substantial history, evaluation isolation, exact resume, game rules, corruption, concurrent writers and desktop interaction. The simulation layout was rendered and inspected.

Artifacts are under `target/relational-validation/`:

- `seed42/` and `seed43/`: full resumable experiment checkpoints and histories.
- `audit-v5-20000/`, `audit-seed42-1000/`, `audit-seed43-1000/`, `audit-seed42-2000/`: scores, behavioural counts, calibration and full illustrative move explanations.

The reproducible audit is `src/test/java/checks/RelationalAudit.java`; after compiling tests, run `checks.RelationalAudit CHECKPOINT OUTPUT_DIRECTORY EVALUATION_GAMES EVALUATION_SEED`.

The user's source checkpoint hash remained `eae97b59a3801f488ba72e8d27d45cd5c9840dce82f3bdcf38c234e943048055`. Experiments were saved separately and no trained parameters are imported into new user runs. Restart the app and choose **Start new run** to use version 6. Resuming an old model intentionally continues its old algorithm.
