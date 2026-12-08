# Contextual neighbours: predeclared single-candidate experiment

Completed: [results](2026-09-06-contextual-neighbours-results.md). The candidate improved terminal calibration but did not meet the primary playing-strength criterion. The original protocol below is unchanged.

Written before implementation or training. Source: `runs/experiment-20260905-125350_v12/checkpoints/game-0003000.model`.

Hypothesis: conditioning only the simple relative-neighbour table on space/mobility reduces interference and preserves or improves play. Rewards, other feature families, exploration, replay, optimizer settings and preview depth stay unchanged.

Eight independent contexts: spaces left after one spawn grouped as 0, 1–2, 3–5, and 6+, each split by at most two versus at least three legal directions on the described board before spawning. These are observations, not rewards. Preview contexts describe hypothetical boards without extra spawn simulation.

Migration duplicates every existing neighbour coefficient and its optimizer exposure into all eight contexts, separately for online and delayed models. Predictions must initially match exactly. Unmodified v12 remains the application default; the experimental harness alone opts in.

Budget: one matched pair, 500 new training games per arm, starting from the same checkpoint and learner RNG state. Training seed-stream initializer 202609060202; frozen evaluation initializer 202609060101, 200 games per measurement. Check for overlap with historical training/validation and previous diagnostic seeds first. Alternate arms in 25-game blocks and reverse order each block. Measure +250 and +500; +500 is primary. Spawn seeds match per game but policies can visit different boards.

Use production trainingDecision, observe and completeEpisode paths. Omit review display/export work equally; v12 reviews delegate to that same completeEpisode path. Save experimental checkpoints under a new runs folder. Source checkpoints are read only.

Primary measure: candidate-minus-v12 paired evaluation score difference at +500, with an approximate 95% interval. Secondary: error drift on the same 30 guaranteed-terminal candidates from the existing 256 highlights; evaluation games below 5,000; training milliseconds per move and games per second; parameter counts. Benchmark fixed-board inference in alternating order with warm caches. Evaluation seeds are reused across monitoring points but are fresh relative to previous diagnostics and training.

Advancement requires a positive primary paired interval, lower terminal prediction drift, and no material performance regression (investigate fixed-work slowdown above 15%). One continuation does not establish robustness across training seeds. Report an inconclusive/worse result; do not automatically add variants or extend training. Lower prediction error alone is insufficient.

Verification before training: unchanged default and legacy behavior; migration preserves predictions/explanations; contextual coefficients update independently; symmetry and active-feature counts preserved; online/delayed vocabularies agree; candidate checkpoint save/resume deterministic.
