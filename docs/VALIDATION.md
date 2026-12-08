# Interpretable prototype validation

## Experimental version 11 — 2026-09-04

The current suite passes **80,454 checks**. V11 lets a trained v8 checkpoint be forked without changing its predictions, weights, optimizer state, replay, histories, or source file. One existing event slot selects the retained event move directly, the second retains preparation sampling, and stored sequences stop before recorded exploratory decisions. Regression checks verify exact persistence, source preservation, direct-event use, boundary recording, and zero complete-game return samples.

A controlled 1,000-game continuation from the user's game-8,582 v8 checkpoint remained stable and took 0.711 ms per observed move versus 0.836 ms in the historical v8 continuation. Over 500 fresh common evaluation seeds, v11 best scored 29,005 versus 29,719 for v8 best; the paired difference was -714 +/- 1,504 points and does not establish a loss or gain. V11 final scored 28,586 versus 28,367 for v8 final, a paired +219 +/- 1,439.

A later paired 2,000-game continuation used the same future game seeds in v8 and v11. On 2,000 new common frozen seeds, v11 improved from 28,707 to 29,768 (**+1,062 +/-720 paired**) while v8 moved from 29,921 to 30,077 (**+157 +/-773**). Final v11 versus final v8 was -309 +/-735, still a tie. V11 reached 2,048 more often but retained fewer 4,096/high-tail games. Its corner rate improved from 48.63% to 50.59%, and guaranteed-terminal estimates fell to 4,291 while actual remaining reward stayed near five. Broad opening estimates still inflate.

The run also exposes checkpoint-selection overfitting. V11's `best.model`, selected by repeatedly reusing 32 validation seeds, averaged 29,010 on the independent 2,000-seed audit; its final model averaged 29,768, a paired +759 +/-733. The change therefore improves a measured calibration defect and allowed continued learning in this run, without proving stronger final play than v8. The desktop presents it as an experimental, separate fork. Full evidence is in the [v11 controlled comparison](analysis/2026-09-04-v11-controlled-comparison.md).

## Speed-only changes — 2026-09-04

The current suite passes **80,446 checks**. The review-off and parallel-evaluation speed experiment was removed from the normal desktop path after the user's 1,000-game continuation was 4.0% slower overall and 3.2% slower per move than the preceding 1,000 games. Frozen evaluation is sequential again. Review-off v8 training remains verified to produce identical game history and learner bytes to review-on training, but it is not presented as a speed optimization. See the [speed experiment report](analysis/2026-09-04-speed-options.md).

## Version 10 — 2026-09-04

The current suite passes **80,445 checks**. [Version 10](analysis/2026-09-04-v10-testing.md) limits each NONE game's actual-return feedback to 32 samples across at most eight existing batches. It avoids the reproduced game-1,394 regression: the 200-game frozen mean is 18,983 after its update versus 11,985 under v9 and 18,638 before the update. Long-run performance is not yet established. Older v9 checkpoints preserve their original behavior; new v10 tests start fresh.

## Version 9 — 2026-09-04

**Subsequent user-run finding:** The [1,400-game review](analysis/2026-09-04-v9-1400-review.md) reproduces a real score decline and excessive influence from an individual NONE game. One exceptional game's full update reduces the frozen 200-game mean from 18,638 to 11,985; disabling only its actual-return feedback yields 18,041. V9's initial calibration improvement is therefore not stable. The shorter release checks below did not establish robustness against this failure.

The current suite passes **80,420 checks**. New coverage verifies that only newly completed NONE games supply actual remaining-score targets, that exploratory outcomes cannot enter an earlier move's replay sequence, that those boundaries persist, and that save/resume and review-export settings preserve identical learning. A controlled shared-offset test verifies stronger correction from actual outcomes than from prediction-based replay alone.

The [v9 implementation and validation report](analysis/2026-09-04-v9-score-feedback.md) records fresh-run comparisons of playing strength, opening/final-move estimates and runtime. The release is a fresh-start learner: no previous model knowledge is imported. Score accuracy is measured independently of game scores; improvements in one metric alone do not establish a better player or perfect calibration.

Two independent 800-game comparisons reduce final-move absolute prediction error by approximately **78% and 65%**, with no observed slowdown per move. Frozen mean scores are **14,970 versus 12,164** for the first root and **12,015 versus 12,599** for the second, each measured over 64 separate common evaluation seeds. Playing-strength results are therefore mixed, and longer-run calibration remains unverified. Including an event-only comparison, the experiment contains 4,000 fresh training games.

## Version 8 — 2026-09-04

At that release, the suite passed **79,730 assertions**, including lightweight learned previews, spawn-gap observations, exploration schedules and budgets, bounded event replay, exact persistence and rendering. The revised LIGHT/LATE schedule is checked across 2,000 synthetic games for predominantly individual random selections, occasional pairs and no triples. Further checks cover resume immediately after a pair and loading original v8 storage without resetting learned predictions or game history. Initial warmup is unchanged. An untrained model still matches random play exactly. A three-game continuation of the actual 6,000-game v7 checkpoint also produced identical results and serialized learner state under old and new compatibility implementations.

In a short 60-game continuation, initial v8 reached a frozen mean of **27,434.7**, compared with **25,873.0** for the v7 control over 80 common evaluation games. The ceiling-on v8 control reached **29,299.4**. Two independent 200-game fresh-start comparisons were mixed: v8 scored higher with one training seed and lower with the other. Runtime per move stayed comparable in these checks. These experiments used the original burst schedule and have not been repeated for the revised individual-choice schedule. These results do not establish a consistent or lasting improvement. Full methods, tables, limitations and the preserved source hash are in the [v8 validation report](analysis/2026-09-04-v8-validation.md).

## Version 7 — 2026-09-04

The later fresh user run reached a 26,156-point frozen mean after 6,000 games on 200 common diagnostic seeds, with substantial improvements in corner and neighbour retention. Recent gains are slower, rare large-reward transitions are scarcely represented in lifetime replay, and absolute value calibration remains problematic. The [fresh 6,000-game analysis](analysis/2026-09-04-fresh-6000-review.md) includes historical game reconstruction, replay inspection and measured runtime. This was analysis only; it did not change the learner or user checkpoints.

At that release, the suite passed **69,795 assertions**, including guaranteed-terminal bounds, outcome sequence backups and trace cuts, symmetric outlier sampling, importance correction, incremental table synchronization, exact persistence and preserving v6 knowledge during an explicit upgrade. An untrained model still matched random play score-for-score across 200 games. See [the outcome replay report](analysis/2026-09-04-outcome-replay.md) for methods, timings, source hashes and limitations.

A paired 200-game continuation from the user's 6,000-game checkpoint ended at frozen means of **19,884.82** for v7 and **19,657.18** for the v6 control on 200 common evaluation seeds. The paired difference of **227.64 ± 1,440.97** does not establish stronger play. Guaranteed-terminal overvaluation is bounded, while broader score calibration remains unresolved. Incremental table updates/copies were about 11.8 times faster in a partial-update microbenchmark; the added sequence learning still increased recorded time per move by about 25% in the continuation. Experimental checkpoints remain separate from the preserved user run.

## Version 6 — 2026-09-03

The version-6 relational policy passed **69,761 regression assertions**, including the existing version-5 coverage. New checks cover per-tile neighbour/border changes, merge identity, rotational/reflection sharing, exact relational explanations, signed parameter learning, combined-error updates and exact version-5 compatibility. Most assertions still check vocabulary bounds over game positions. Full current results and limitations are in [the relational-model report](analysis/2026-09-03-relational-model.md).

Two fresh training roots reached frozen 200-game means of **13,875.9 ± 854.2** and **13,932.5 ± 822.5** after 1,000 games. One continued to **15,343.7 ± 939.8** after 2,000. Corner retention improved in that continuation, but neighbour retention did not outperform the earlier model, and absolute remaining-score estimates still overestimate guaranteed-terminal actions. The new vocabulary is expressible and faithfully explained; these tests do not establish a fully learned corner strategy or solve all calibration problems.

The substantive regression checks include:

- Every initial contribution is zero, including the immediate-points curve. Immediate points remain observable.
- Repeated tied choices match uniform random selection and can choose every legal direction.
- Across 200 evaluation games with seed 9876, every fresh-model score equals its corresponding random-baseline score exactly. Both means are **1,155.4**. Evaluation and explanation capture leave serialized learner state unchanged.
- Synthetic return targets can teach the additive model to prefer a zero-immediate-point move over a scoring move. This checks representational capability; it does not establish which move is best in an actual game.
- Both learner types perform actual training and preserve identical subsequent games, parameters, replay and RNG progression after save/reload.
- Initial saved evaluations equal random play; diagnostic snapshots preserve all legal ties and zero contributions. Learned explanation terms sum to the actual predictions and their differences.
- Checkpoints using the old immediate-score policy are rejected with a fresh-start message, without changing their files. Version-1 and version-2 neural checkpoints remain compatible.
- Pausing and inspecting alternative explanations consume no gameplay randomness; Step executes the displayed upcoming move. Restarting a simulation seed reproduces the initial board and choice. Desktop Stop & Save completes and saves consistent history.
- Starting two new runs in the same desktop window chooses different root seeds by default. Entering a generated seed explicitly reproduces its game history and serialized learner state. Full 64-bit seed values survive entry without rounding. Resumed training continues with different per-game seeds. Separate CLI checks cover omitted seeds, `--seed random`, and `--seed 42`.
- Stable completed-game consolidation stores transitions in both recent and lifetime replay. Two hundred alternating 100/300-point outcomes converge near 200; one subsequent zero-point outcome lowers the estimate by less than 10 points instead of replacing it.
- Stable learners reject the retired whole-game return update path, preventing it from being reintroduced accidentally.

The suite also covers game rules, exact spawn weights, direction-sensitive move traces, checkpoint corruption and concurrent writers. Learning, simulation and insight screens were rendered and visually inspected. Current documentation screenshots show a zero-game model; its 32-game validation evaluation has the same 1,101-point rounded mean as the corresponding random baseline.

Small regression training runs and the pristine zero-weight checkpoint are stored under `target/test-results`; they do not initialize new user runs. Older results below remain historical and do not describe the version-5 learner.

## Version-5 stable learner

The user's 8,888-game version-4 run demonstrated repeated policy collapses on common frozen seeds. A controlled continuation from its game-4,000 checkpoint isolated the effect. After 500 more training games, a review-disabled branch averaged 13,777.2 ± 471.8 over 500 fresh common evaluation games, while the version-4 full-return review branch averaged 8,889.9 ± 337.3. Both started from 16,001.7 ± 538.8. The full-return review caused most of that collapse, while the decline in the review-disabled branch showed that recent-only constant-rate learning was also unstable.

Version 5 replaces both mechanisms for fresh interpretable runs. Moves enter a 32,768-transition recent buffer and a 131,072-transition uniform lifetime reservoir. Optimizer batches mix the two stores and limit repeated samples from one game. The action-value target is the single score transition plus a delayed continuation estimate. Per-parameter evidence counts reduce the rate for frequently supported facts while keeping a nonzero floor.

Three target variants were tried during development with seed 42. An eight-step bootstrapped target learned quickly but drifted after approximately 1,000 games. A complete remaining-score target briefly reached a similar level and then declined strongly. Both were rejected. The retained one-step target learned more gradually and remained stable through 3,000 games.

The retained run is under `target/diagnostics/stable-one-step-seed42` and was trained in two sessions. Six checkpoints were evaluated without learning over the same 500 games using evaluation seed **20260909**:

| Checkpoint | Mean score | Approximate 95% margin | Median | Scores below 5,000 |
| --- | ---: | ---: | ---: | ---: |
| 700 | 10,409.4 | 391.5 | 10,262 | 33/500 |
| 1,000 | 10,837.3 | 404.9 | 11,858 | 33/500 |
| 1,700 | 11,129.7 | 397.7 | 12,096 | 23/500 |
| 2,000 | 11,371.9 | 414.6 | 12,120 | 25/500 |
| 2,500 | 11,491.1 | 421.4 | 12,102 | 22/500 |
| 3,000 | 11,780.4 | 446.4 | 12,214 | 30/500 |

This common-seed series shows slow improvement without the large down/up trajectories seen in version 4. It is one training seed and one development evaluation set, so it establishes the intended stability behavior rather than a general performance guarantee. Future algorithm comparisons need other training seeds and a new final evaluation seed.

## Historical version-4 after-game review extension

These checks and measurements describe the retired version-4 full-return extension. That implementation is preserved when an old checkpoint is resumed, but fresh version-5 interpretable runs do not use it.

The comparison started from two copies of `runs/experiment-20260903-162421/latest.model`, after 5,000 games with training root seed 42. Its SHA-256 before and after the experiment was `96580238979eef1268b0828e83fc09fa15f6a08b912a683a29ef317c0f46462f`. The source run was never written. All experiment files are under `target/review-comparison-5000`.

One copy enabled reviews; the other retained the original one-step learner. Both continued for 200 games using the saved game-seed stream. Different learned actions subsequently produce different trajectories. Each candidate was evaluated without learning on the same 200 games with evaluation seed **20260905**, separate from the run's scheduled validation seeds. Selection uses the final checkpoint, not the best result on these evaluation seeds.

| Variant | Additional training games | Training seconds | Evaluation mean ± approximate 95% margin | Median | Scores below 5,000 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Starting model | 0 | — | 12,566.4 ± 718.2 | 12,484 | 5/200 |
| After-game reviews | 200 | 26.2 | 15,210.6 ± 876.8 | 15,394 | 1/200 |
| Original learner, equal games | 200 | 12.6 | 12,903.9 ± 834.5 | 12,390 | 7/200 |
| Original learner, similar time | 430 | 27.5 | 13,121.5 ± 710.4 | 14,404 | 1/200 |

The reviewed model averaged about 17.9% more than the equal-game control and 15.9% more than the similar-time control. The time comparison stops at progress/game boundaries and overshot the review budget by about 1.3 seconds. Timings include scheduled validation and checkpoint/export writes but exclude compilation and the separate 200-game evaluations. They are local measurements, not hardware-independent benchmarks. The similar-time control also had 1/200 low-scoring games, so the experiment does not establish improved low-score frequency over that control.

This is one continuation from one trained model. It does not establish performance from scratch, across independent training seeds, or over longer training. Once used to guide development, these evaluation seeds should be treated as development data; later final assessments need fresh seeds. No constants were tuned against this comparison.

Run the optional comparison after compiling the test sources: `checks.ReviewExperiment SOURCE_CHECKPOINT EMPTY_OUTPUT_DIRECTORY ADDITIONAL_GAMES`. It is separate from the regression suite. It rejects review-enabled source models and verifies the source checksum. `comparison.csv`, per-variant evaluation scores, source metadata, and both continued models are retained in the output folder. The current UI's Game reviews screenshot uses this experiment; the other documentation screenshots show an untrained model.

## Historical pre-stability policy: user's 2,000-game run

Run folder: `runs/experiment-20260903-162421`. The user trained 2,000 games across two sessions with root seed 42. The saved run contains 1,072,961 observed moves and 134,089 learning updates. Each training game used a different seed; exploration reached its 5% minimum at game 430.

To investigate an apparent plateau, three frozen checkpoints were evaluated on the same separate set of 500 games with evaluation seed 20260904. No additional training was performed during this comparison.

| Checkpoint | Mean score | Approximate 95% margin |
| --- | ---: | ---: |
| After 800 training games | 10,727.2 | 405.4 |
| After 1,900 training games | 12,132.7 | 425.8 |
| After 2,000 training games | 12,707.6 | 463.2 |
| Random legal moves | 1,092.8 | 47.9 |

The final model averaged about 18.5% more than the game-800 model on this evaluation set. The run's 32-game validation set had instead selected game 1,900 as best. These measurements concern one training seed; they do not establish performance across independent training runs. Future decisions based on this comparison make these evaluation seeds part of the development process, so a final assessment should use another seed set.

## Historical acceptance run: retired immediate-score policy

Run folder: `runs/interpretable-seed42` (generated files are ignored by Git).

1. Train 1,000 games with seed 42, evaluating 32 games every 100 training games.
2. Exit the process.
3. Reload `latest.model` in a new process and train 100 additional games.
4. Inspect the saved milestone history and explain moves with the saved model.
5. Evaluate the validation-selected checkpoint and the initial untrained checkpoint on a separate set of 200 games with seed 9876.

The resumed run contains 1,100 games across two sessions, 481,994 observed moves, 60,218 updates and 12 explanation milestones. Recorded training time across both sessions is 77.5 seconds, including evaluation/saving inside the training timer but excluding launcher compilation and process startup. This is one local run, not a hardware benchmark.

The highest validation mean occurred at game 800: 11,303.9 on the fixed 32-game validation set. The final game-1,100 checkpoint has validation mean 9,872.3; later training did not monotonically improve this metric.

| Independent evaluation, seed 9876, 200 games | Mean score | Approximate 95% margin | Median | Highest score |
| --- | ---: | ---: | ---: | ---: |
| Validation-selected interpretable model, game 800 | 10,528.6 | 626.1 | 11,468 | 26,596 |
| Untrained interpretable model | 2,034.8 | 140.6 | 1,600 | 5,380 |
| Random legal moves | 1,155.4 | 95.7 | 1,038 | 4,712 |

That older untrained interpretable model included known immediate official points; its learned continuation weights were zero. It was therefore a greedy immediate-score baseline. The revised policy removes that fixed contribution and learns the entire action value, so the old before-learning score of 2,034.8 is no longer its baseline.

These results use one training seed. They do not establish performance across independent training runs or compare architectures under equal computation budgets. The checks establish that explanations faithfully expose the calculation; they do not establish that every learned preference is causally correct or that value estimates are calibrated.

These files have been preserved, but current code rejects the old interpretable checkpoint format. Its saved CSVs remain available as historical records. Resuming under the new policy requires starting a new run in an empty folder.

## Current verification commands

```powershell
.\run.ps1 test
.\run.ps1 report --model target/test-results/untrained/latest.model
.\run.ps1 evaluate --model target/test-results/untrained/latest.model --games 200 --seed 9876
.\run.ps1 explain --model target/test-results/untrained/latest.model --board "2,2,2,4,0,4,0,0,0,0,8,0,0,0,0,0" --seed 0
.\run.ps1 gui --model target/test-results/untrained/latest.model
```

The earlier validation also loaded `runs/prototype-seed42/latest.model` as a version-1 neural checkpoint, retaining its 2,000-game history. Current portable fixtures verify that version-1 and version-2 neural state and version-3 interpretable state are preserved and can be saved in version 5 without changing their learning method.
