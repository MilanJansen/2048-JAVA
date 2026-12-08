# V12: traced update interference and changed decisions

This follows the [600-game checkpoint comparison](v12-frozen-2900-3000-3100/analysis.md). It diagnoses saved checkpoints 3,000 and 3,100 from `runs/experiment-20260905-125350_v12`. No production sources, application build, or saved models were changed.

## What is now demonstrated

Learning from ongoing positions can undo corrections learned from immediate endings. This is directly observable in a bounded replay experiment, rather than only inferred from the historical graph. The simple relative-neighbour table is the largest source of historical inflation on the fixed ending-board sample. However, neither this finding nor the counterfactual tests establishes a complete explanation of the playing-strength decline.

## Where the extra ending-board points came from

The same 30 guaranteed-terminal candidate moves from the earlier 256-highlight audit were evaluated by both checkpoints. Their correct remaining score equals the immediate slide reward. Mean overprediction increased from 8,473.884 to 8,901.021: +427.137 points.

| Contribution family | Change in the complete estimate, points |
| --- | ---: |
| Relative neighbours | +616.951 |
| Shared estimate | +48.317 |
| Relative position and equal-value count | +59.928 |
| Access to equal tiles | +64.725 |
| Space with available directions | −122.040 |
| Immediate game-over probability | −101.892 |
| Space created with space remaining | −59.688 |
| Preview adjustment | −63.587 |
| Remaining families combined | −15.577 |
| **Total** | **+427.137** |

The negative adjustments are learning in a useful direction for these known outcomes, but are outweighed by increases elsewhere. Individual coefficients are not independent causal statements about strategy: the score is the sum of all matching factors.

## Direct replay trace

An isolated checkpoint-3,000 learner performed exactly 128 production replay updates, using only its existing stored experience. No new games were played or added. An instrumented copy of `Learner.java`, built outside the application, intercepted calls to the unchanged `RelativeModel.fit` implementation.

For each batch, two temporary models started at exactly the same pre-update state. One neutralized the prediction residuals of immediate-ending samples; the other neutralized the residuals of all other samples. Both retained the same batch size, sample weights, exposure counts and normalization. Only the original full update advanced the main diagnostic learner. Counterfactual changes need not add exactly because the optimizer includes bounds and nonlinear preview effects.

Across 4,096 sampled records, only 14 were immediate endings (0.342%); nine came from event replay. This is not 14 independent games. Stored recent replay contained 54 endings among 32,768 records; lifetime replay contained 279 among 131,072 records. Long games naturally make endings a small fraction of move records.

| Cumulative local effect on the same terminal probes | Points |
| --- | ---: |
| Other-sample residuals only | +482.74 |
| Immediate-ending residuals only | −454.58 |
| Nonadditive remainder | −7.01 |
| **Actual net change** | **+21.14** |

The 114 batches containing no immediate-ending sample raised probe estimates by 463.76 points in total. The other 14 batches lowered them by 442.61. Corrections are present, but can be undone by other updates.

This local trace is not a reconstruction of the historical 100-game interval: it adds no new experiences and uses the checkpoint's current replay. It establishes that the interference mechanism operates here, not its exact contribution to the historical decline or its long-run trend.

## What changed in move selection

The checkpoints selected different moves on 22 of the same 256 stored review highlights. None of those switches changed the analytic immediate game-over probability. These selected highlights are not a representative sample of all game states.

Preview adjustments and simple neighbour contributions had the largest total absolute changes in the preference between the old and new moves. At checkpoint 3,100, the preview was necessary for the new move to outrank the old move in 11 of the 22 cases. This does not mean the preview caused all 11 historical switches: board weights and trust interact, and the old checkpoint also used preview.

For example, on saved game 3,070, move 533, the old checkpoint preferred DOWN over UP by 70 points; the new checkpoint preferred UP by 154. The change in preview adjustment shifted the comparison 423 points toward UP, while the change in neighbour contributions shifted it 145 points back toward DOWN. Those changes explain the reversal, but do not establish which action actually has the higher expected return.

## Targeted neighbour-weight swap

To test whether neighbour changes merely inflated values or also affected play, two frozen counterfactuals exchanged only family-2 relative-neighbour entries. Each played the existing 200 evaluation seeds from the first comparison. There were exactly 400 additional evaluation games, no training. All other coefficients and preview trust remained with the recipient checkpoint.

| Frozen model | Mean score | Change against its own original, approximate paired 95% interval |
| --- | ---: | ---: |
| Original 3,000 | 11,787 | — |
| 3,000 with 3,100 neighbour weights | 10,765 | −1,022 ±843 |
| Original 3,100 | 10,421 | — |
| 3,100 with 3,000 neighbour weights | 10,686 | +264 ±857 |

The newer neighbour weights hurt play when inserted into checkpoint 3,000 on this seed set. Restoring the old neighbour weights in checkpoint 3,100 did not convincingly restore its strength. Thus there is evidence that the changes matter to play, but an isolated rollback is not a demonstrated repair. Other weights have changed too, and learned components interact.

These are post-hoc diagnostics on reused seeds, not an independent confirmation of a proposed learner improvement. Intervals are approximate and have no multiple-comparison adjustment.

## Recommended next candidate, not an implemented fix

The simple neighbour table currently assigns the same contribution to a relative neighbour pair regardless of the board's overall available space or mobility. The separate space term changes the board total, but cannot change the value of that particular relationship depending on crowding.

A focused candidate is to make this one family context-dependent, so crowded and open positions can learn different neighbour values. Context would come from existing space/mobility observations; values would still start from or be updated by score feedback, with no preset corner preference or terminal penalty. Avoid changing replay, rewards, preview depth and the vocabulary simultaneously.

This has a tradeoff: separate contexts reduce direct interference but also share fewer examples. The implementation should keep the same number of active lookups and bound context growth. It must be benchmarked; the analysis does not establish zero runtime cost.

Before proposing a full new version, evaluate one such candidate against unchanged v12 over a predeclared equal training budget. Judge both frozen game scores on fresh seeds and prediction drift on fixed probes. Merely lowering predicted scores, or performing well on the already examined seeds, is insufficient. The precise context partition and training budget should be settled as part of that experiment rather than chosen after seeing outcomes.

## Artifacts and reproduction

- [Historical factor deltas and replay counts](v12-update-trace-3000-3100/summary.txt)
- [Per-update measurements](v12-update-trace-3000-3100/updates.csv)
- [Changed decisions and source boards](v12-update-trace-3000-3100/choices.csv)
- [Per-factor preference changes](v12-update-trace-3000-3100/choice-factors.csv)
- [Neighbour-swap results](v12-neighbour-swap-3000-3100/summary.txt)
- [Neighbour-swap game scores](v12-neighbour-swap-3000-3100/scores.csv)

Run `tools/analysis/Trace-V12Updates.ps1` with a fresh output directory to reproduce the 128-update trace. It compiles the instrumented source copy and `V12UpdateTrace.java` under `target/v12-update-trace`, never into the application classes. `V12NeighbourSwap.java`, compiled with the unmodified production sources into its own class directory, reproduces the two frozen counterfactuals. Both helpers verified source checkpoint hashes remained unchanged.
