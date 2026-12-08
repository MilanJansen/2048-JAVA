# Version 9: observed score feedback and exploration isolation

This version addresses the inflated predictions diagnosed in the [5,242-game v8 review](2026-09-04-v8-5242-review.md). Fresh runs start with zero learned values. The player retains the same explainable facts and lightweight preview; the reward is still official score alone.

## Implemented changes

- Newly completed NONE games supply actual remaining-score targets in up to four slots of each existing 32-example batch. A target is final score minus score immediately before the sampled move. It is not a score bonus, an average-game comparison or a claim about the best possible continuation.
- These targets are restricted to the just-completed game and discarded after its existing learning batches. No old-policy return targets are carried into later games. Missing provenance, any recorded exploration, or an assignment to WARMUP/LIGHT/LATE makes the game ineligible.
- One event slot can now select the important move itself; the other retains preparation sampling. Actual exploratory actions still provide one-step evidence about their own outcomes.
- Stored recent sequences and event windows are split before every exploratory decision. A random action may start a sequence but cannot appear later in an earlier action's backup. Current-policy trace cuts remain in place within the retained segments. These boundaries survive saving and loading.
- NONE-game score diagnostics compare estimates recorded during play with actual outcomes before learning from that game. The last 100 such readings are retained, shown in Exploration & replay and exported as `score-accuracy.csv`. Opening and final-move accuracy are shown separately from game scores.

The 32-example batch, maximum 16-move sequence, number of optimizer batches, shared update bound, ordinary recent/lifetime reservoirs and preview representation are unchanged. Return samples replace other samples. Recent sequence storage retains at most 128 segments and 65,536 moves; event storage keeps the existing bounds. Model parameters are shared, so evidence can still generalize between similar positions. The isolation rule governs which observed rewards can enter an earlier move's target; it does not promise that unrelated predictions can never change.

## Checks and packaging

The suite passes **80,420 checks**, including:

- Zero initial estimates and exact equivalence to random play over 200 frozen games.
- Actual NONE-game targets, rejection of exploratory or missing-provenance games, and expiry of return targets before subsequent games.
- Identical learning with saved game-review details enabled or disabled.
- Direct event selection and exploration boundaries before and after serialization.
- Exact v9 save/resume of learning, exploration, replay and score diagnostics.
- A controlled shared-offset fixture: both estimators start with an extra 102,400 points. Actual NONE-game feedback reduces that offset more than prediction-based replay alone.
- Rendering of the updated desktop overview, including a saved 600-game model with populated accuracy readings.

The release jar is built at `target/v9-release/2048-lab.jar`. Its CLI help, fresh headless training, saving and loading/reporting were checked. The normal `run.ps1` and `run.sh` launchers rebuild the updated sources. Existing user models and the already-open application were not modified.

## Fresh-run experiment

The comparison uses two independent training roots, `2026090451` and `2026090452`, with 800 games per model. All models start from zero. The first root compares v8, direct events with exploration boundaries but no actual-return targets, and full v9. The second root compares full v9 then v8, reversing their execution order. All use the revised individual-choice exploration schedule; none uses the original three-move bursts.

Each run uses 16 validation games every 200 games. Final measurements use the same 64 separate evaluation seeds, generated from `2026090459`, with no learning or deliberate exploration. Detailed game-review exports are disabled equally for every experimental mode; score feedback remains active. Results are stored under `target/v9-validation/fresh-01`, driven by `src/test/java/learning/ScoreFeedbackExperiment.java`.

First training root:

| Mode | Frozen mean | Approx. 95% mean margin | Opening estimate | Mean final-move estimate | Final-move absolute error | Recorded ms / move |
|---|---:|---:|---:|---:|---:|---:|
| v8 | 12,164 | ±1,286 | 7,431 | 4,632 | 4,627 | 0.726 |
| Direct events and boundaries | 11,959 | ±1,182 | 11,755 | 4,527 | 4,522 | 0.654 |
| Full v9 | 14,970 | ±1,370 | 11,859 | −300 | 1,033 | 0.621 |

For this root, full v9's paired score advantage over v8 is +2,806 ±1,999 points. Direct events without observed returns yield −205 ±1,776. These are approximate intervals over game seeds, not repeated-training uncertainty. Final-move absolute error is computed from each realized ending individually, so positive and negative errors cannot cancel in that column.

A separate behavioural audit of the same frozen games confirms that, among actions guaranteed to end play for every possible spawn, v8 estimates 4,563 remaining points while earning 3.7 on average; full v9 estimates −679 while earning 4.2. This is a substantial reduction in overestimation, with residual underestimation. A realized ending is not always guaranteed in advance, so these subsets are reported separately.

Second training root:

| Mode | Frozen mean | Approx. 95% mean margin | Opening estimate | Mean final-move estimate | Final-move absolute error | Recorded ms / move |
|---|---:|---:|---:|---:|---:|---:|
| v8 | 12,599 | ±1,509 | 7,228 | 4,303 | 4,298 | 0.716 |
| Full v9 | 12,015 | ±1,211 | 15,252 | 1,362 | 1,523 | 0.633 |

For this root, full v9's paired score difference is −584 ±1,991 points. Among guaranteed-ending actions, v8 estimates 4,232 points while earning 5.6; full v9 estimates 1,309 while earning 3.5. The second root still overestimates these endings, despite a substantial reduction. The audit reproduces the experiment's evaluation scores exactly.

Across the two roots, final-move absolute error falls by approximately **78% and 65%**. Opening estimates are closer to the observed mean scores in both comparisons, but still miss by about 3,100–3,200 points, with opposite signs. Playing-strength results are mixed: the first root improves, while the second has a small decline within the evaluation uncertainty. There is no basis yet to promise consistently higher game scores. Scores below 5,000 occur in 2/64 and 6/64 v8 games versus 1/64 and 0/64 v9 games; these small counts do not establish a reliable failure-rate reduction.

The complete experiment contains 4,000 fresh training games across five runs, followed by 64 independent frozen evaluations per model. Full v9 records 0.621 and 0.633 milliseconds per training move versus 0.726 and 0.716 for its controls. No slowdown is observed in this screening. Full results and per-game values are in `target/v9-validation/fresh-01/results.csv` and each run's `independent-evaluation.csv`; guaranteed-ending audits are under `target/v9-validation/audit-451-*` and `audit-452-*`.

This screening does not establish perfect calibration, long-run convergence or consistent superiority for every training seed. Negative estimates are possible with the unconstrained learned approximation; no hard output ceiling or death penalty has been added. Recorded time includes evaluation and saving, and models encounter different game lengths and patterns. Timing supports bounded practical overhead in this test, not a universal speedup.

## Starting a fresh run

Restart the app using `run.ps1` or `run.sh`, keep Interpretable ranking selected, choose an empty output folder and select **Start new run**. The interface identifies new interpretable runs as v9. Resuming an old model keeps its older learning method; the legacy upgrade button is not the route to v9. No earlier model weights are imported into a fresh run.
