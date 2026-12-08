# Contextual-neighbour experiment: better calibration, no established score improvement

The [predeclared experiment](2026-09-06-contextual-neighbours-plan.md) is complete. Exactly 500 new games were trained in each of two arms. The candidate changes only the simple neighbour table, splitting it into eight space/mobility contexts. It did not meet the advancement criteria and remains experimental. Standard new runs continue to use v12.

## Scores

Both arms began from the game-3,000 checkpoint and produced identical scores on all 200 fresh evaluation seeds before training. Each subsequent observation used those same evaluation seeds with learning and exploration disabled.

| Additional training games | Unchanged v12 | Contextual neighbours | Candidate minus v12 |
| --- | ---: | ---: | ---: |
| 0 | 11,761 | 11,761 | 0 |
| 250 (monitoring) | 10,150 | 12,702 | +2,553 |
| 500 (**primary endpoint**) | 10,609 | 10,869 | +260 |

The primary paired difference was +260.28 points, with an approximate 95% interval of −593.82 to +1,114.38. This does not demonstrate an improvement. It also does not establish that the two learners are equivalent. There is only one continuation per arm, so the interval measures variation across these evaluation seeds, not across independently trained models.

The candidate's own midpoint-to-final change was −1,833.24 points, or −14.4%, with an approximate paired 95% interval of −2,782.31 to −884.17. This is a secondary comparison. The tempting midpoint advantage did not persist, which is why the predeclared final endpoint matters.

Final evaluation games below 5,000: v12 22/200 (11%); contextual 20/200 (10%). Mean training scores across the 500 games were 10,622 and 10,842 respectively. Neither result establishes a meaningful reduction in low-score games.

## Prediction drift

The same 30 guaranteed-terminal candidate moves from the earlier audit were scored at each observation. Their correct remaining score is exactly the immediate slide reward. These are selected review highlights, not a representative sample of all positions.

| Additional training games | v12 mean overprediction | Contextual mean overprediction |
| --- | ---: | ---: |
| 0 | +8,474 | +8,474 |
| 250 | +8,599 | +6,499 |
| 500 | +9,072 | +6,661 |

Overprediction rose by 599 points in the control and fell by 1,813 in the candidate. The final contextual error was about 27% lower than v12's, but remained substantial. The candidate lost playing strength between the midpoint and endpoint while retaining most of this calibration improvement. Thus improved terminal calibration alone did not prevent the observed decline.

This supports the narrower hypothesis that sharing the same neighbour coefficient across different board contexts contributes to interference. It does not show that this single table change solves the learning ceiling or that prediction inflation is irrelevant to move quality.

## Runtime and size

| Measure across 500 training games | v12 | Contextual |
| --- | ---: | ---: |
| Moves | 324,663 | 330,093 |
| Active training seconds | 149.11 | 152.90 |
| Milliseconds per move | 0.4593 | 0.4632 |
| Parameters at endpoint | 134,800 | 136,652 |

Training cost per move increased by about 0.86%. Total training time increased by about 2.5%, partly because the candidate played more moves. Review display/export work was omitted equally in both arms, so these are controlled learner timings rather than a benchmark of the whole GUI workflow.

The initial short fixed-work inference benchmark suggested a 40% slowdown, but its individual timings ranged widely (roughly 10–19 ms). As required by the plan's performance threshold, a longer fixed-work check used the same 256 boards, 32,768 decisions per measurement, six alternating measurements per arm, and warmup rounds. Median wall times were 402.67 ms for v12 and 384.23 ms for contextual; median main-thread CPU times were 406.25 and 375.00 ms. These measurements do not substantiate a material slowdown. They do not establish a general speed advantage either. The follow-up played no games and performed no learning.

## Implementation and validation

Only family-2 neighbour keys gained context. Contexts use 0, 1–2, 3–5 or 6+ spaces after one spawn, crossed with at most two or at least three legal directions before spawning. They encode observations, not strategic rewards. The same number of neighbour occurrences contributes to a prediction. Other features, score targets, exploration, replay and preview depth are unchanged.

The experimental fork duplicates original neighbour weights and optimizer exposures into all contexts, separately preserving the online and delayed estimates. Descriptions expose the context directly. Internal relative-vocabulary version 2 persists this mode; normal v12 remains vocabulary 1. Older application builds reject experimental checkpoints. The updated application identifies them as experimental contextual neighbours when loaded.

Validation passed: 121,164 regression checks, including default untrained behavior, migration prediction equality, symmetry, unchanged active feature count, independent context updates, target synchronization, explanations, checkpoint round-trip and deterministic resumed training. All 200 starting evaluation scores matched exactly. Evaluation learner payloads remained unchanged; final experiment checkpoints round-tripped exactly. The original source checkpoint SHA-256 remained unchanged.

The harness also preserves inherited training time when saving a fork with its original 3,000-game history. The first experiment build's timing metadata was corrected in the generated experiment checkpoints only, with unchanged learner payloads verified. CSV active times above remain incremental experiment measurements.

## Decision and available artifacts

Keep unchanged v12 as the default. Preserve this implementation as an opt-in experimental candidate; do not select its midpoint checkpoint after the fact and describe that as a successful endpoint. No additional variants or expanded training runs were started.

The experiment narrows the problem: context reduces a real source of prediction drift, while the score decline still needs an explanation. A further algorithm change should follow a separate, specific proposal rather than automatic retuning of these context boundaries.

Generated checkpoints are under `runs/experiment-20260906-contextual-neighbours/v12/` and `runs/experiment-20260906-contextual-neighbours/contextual/`. They retain the source game history and add this experimental session. Review recording is disabled for these experiment forks; the source run's setting is unchanged. These files are preserved for comparison, not recommended as replacements based on this result.

- [Metrics](v12-contextual-neighbour-trial/metrics.csv)
- [All evaluation scores](v12-contextual-neighbour-trial/evaluation.csv)
- [Training games and timings](v12-contextual-neighbour-trial/training.csv)
- [Statistical summary](v12-contextual-neighbour-trial/summary.txt)
- [Longer inference measurements](v12-contextual-neighbour-trial/longer-inference-benchmark.csv)
- [Source checkpoint hash](v12-contextual-neighbour-trial/source-sha256.txt)

Reproduction uses `tools/analysis/ContextualNeighbourExperiment.java`, compiled alongside the main sources into a separate class directory. Run it with the source run directory and a new experiment output directory. `ContextualExperimentFollowup.java` provides the longer inference-only check. The experiment constants and criteria are recorded in the linked predeclared plan.
