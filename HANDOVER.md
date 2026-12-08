# 2048 Learning Lab — project and conversation handover

Updated **8 December 2026** from the conversation, current source, saved run exports and existing analyses. This handover involved no training, gameplay experiments, model changes or app restart. Historical results below are not new measurements.

## 1. Read this first: current direction

- The user has chosen to **use the well-performing v8 model and leave v13 for later**. Do not automatically resume attempts to repair v13 or launch experiments.
- The last model opened for the user was `runs/experiment-20260904-154307_new/latest.model`: **v8, 7,500 training games**. It is also the source of the simulation examined below.
- **Source-code default for a fresh interpretable run is still v13.** Loading/resuming a v8 checkpoint preserves v8. The request to use v8 did not change the default constructor. Do not tell the user that “Start new run” starts v8.
- The last discussion analysed a v8 simulation with seed **2026**, final score **36,404**, highest tile **2,048**, and **1,896 moves**. The final corner departure was defensible; it did not establish that the whole game was optimally played.
- This task requested a context handover and short model assessment, not further algorithm work. No new algorithm or long test is currently agreed.

Suggested first instruction in a new context:

> Read HANDOVER.md in the project root. Preserve the existing runs and any uncommitted code. We are using v8 and have postponed v13. Explain proposed work and its specific purpose before launching costly experiments; do not infer that the handover requests implementation.

## 2. User goals and working preferences

The original project was an unfinished Java 2048 game-playing experiment. The prototype now supports headless learning, saved/resumable models, slower visible simulation, charts, game reviews and human-readable explanations.

Essential requirements:

1. **Official score is the only reward.** Do not prescribe corner strategy, award survival bonuses, add arbitrary terminal penalties, or hard-code immediate points into action selection. Observations about position, risk or merges may be inputs whose effects are learned.
2. **Fresh models should behave like random legal play.** Interpretable weights start at zero and tied best estimates are broken randomly. No neural knowledge or prior trained experience is imported into a fresh run.
3. **Explain individual moves in human terms.** Show actual contributions and comparisons with alternatives, and provide an overview of learned factors. Distinguish model contributions from measured extra score and causal strategic rules.
4. **Relative relationships are the desired core.** Include stages between values, borders/corners, neighbours, ties for largest value, empty space and interactions. Absolute size should be a numeric input to shared factors, not a separate copy of every relationship for every tile value.
5. **Combination adjustments may be positive or negative.** Avoid claiming that overlapping factors are independent evidence. A tidy explanation is not proof of correct learning.
6. **Keep exploration, but make it controlled.** The user accepted NONE/LIGHT/LATE groups and occasional consecutive random decisions, but rejected forced random bursts and three consecutive exploratory moves as the normal behaviour.
7. **Learn from rare high/low outcomes without letting one game erase accumulated learning.** Do not misattribute predictable exploratory failures to ordinary policy decisions. This remains a central motivation and is not fully solved.
8. **Performance matters.** Account for cost per move as well as time per game; successful games naturally last longer. Avoid exponential lookahead or growing unbounded work.

The user was frustrated by large speculative tests, repeated unsuccessful rewrites and excessive token use. They permit thoughtful experiments with a concrete hypothesis, bounded work and an interpretable result, but most recently asked to do training/performance testing themselves while the assistant runs regression checks. Discuss rather than treating every question as authorization for another model version. Routine authorized actions should not trigger repeated permission questions.

## 3. Workspace and operational notes

- Root: `C:\Users\janse\Documents\Prive\Git_repos\2048-JAVA`.
- Windows / PowerShell. JDK 17+; no external Java runtime dependencies, ML framework, GPU or cloud service required.
- Installed JDK used successfully: `C:\Program Files\JetBrains\IntelliJ IDEA Community Edition 2024.2.3\jbr`.
- Before publication, the branch was `master` at `3d83af0` (“Changes to core play AI”), with the prototype changes still uncommitted. The user subsequently requested a PR; the accumulated source, tests, tools, documentation and screenshots are being published on `codex/2048-learning-lab`.
- Check the current Git status rather than assuming the pre-publication state still applies. Preserve any remaining uncommitted work; do not reset/clean it or assume untracked files are disposable.
- `runs/` and `target/` are gitignored. Trained models are local assets; a Git checkout alone will not preserve them. Preserve them independently when moving the project.
- No `AGENTS.md` was found in the repository during this handover.

Open the user's chosen v8 model:

```powershell
.\run.ps1 gui --model runs/experiment-20260904-154307_new/latest.model
```

The launcher compiles and packages the current app before opening it. The model's saved learner version controls its policy. Loading a model for watching also loads its results; it does not start training. To continue v8 in the UI, use **Resume latest** and choose that run's `latest.model`. The number of games is the number of additional games requested.

Useful commands, only when requested/appropriate:

```powershell
.\run.ps1 --help
.\run.ps1 test
.\run.ps1 report --model runs/experiment-20260904-154307_new/latest.model
.\run.ps1 train --games 1000 --resume runs/experiment-20260904-154307_new/latest.model
```

The last command really trains and writes to the run; it is documentation, not a requested next action. Use a separate output directory for an experimental continuation. Stop via the app's **Stop & save** mechanism so it finishes the current game and checkpoints.

When launching a GUI from the assistant's shell, use the desktop/escalated permission path required by the environment. `.\run.ps1` has an approved prefix. **Do not restart an app just because `Get-Process` reports an empty window title/zero handle.** That happened previously despite the user's visible app and annoyed them. An empty shell window check is not proof of launch failure.

For native UI inspection use the current computer-use skill. A previous screenshot request timed out waiting for app approval; the user supplied seed and score instead. Do not try to scrape process memory as a substitute.

## 4. Model inventory and measured strength

### Best-supported strong models

The most useful strong-model comparison is the existing **2,000-game common-seed frozen audit**, not the highest value of the app's repeatedly reused 32-game validation set:

| Policy / checkpoint | Training games | Independent mean score | Approx. 95% margin | Assessment |
| --- | ---: | ---: | ---: | --- |
| `runs/ab-v8-9582-plus2000/latest.model` | 11,582 | 30,077 | ±543 | Strong established v8 descendant |
| `runs/ab-v11-9582-plus2000/latest.model` | 11,582 | 29,768 | ±524 | Similarly strong; better terminal calibration |

Paired v11-minus-v8 difference: **−309 ±735 points**. This did not establish that either final policy was stronger. V11 improved from its own game-9,582 checkpoint by **+1,062 ±720**, while v8 changed by **+157 ±773**. These are evaluation-seed intervals for these trained policies, not estimates over many independent training runs.

V11 changed replay selection while preserving the v8 representation and weights at the fork. This is the best evidence that a targeted change could improve one weakness without destroying strong play. It did **not** solve all prediction inflation or prove a general algorithmic superiority.

Source: [v11 controlled comparison, including the later 2,000-game continuation](docs/analysis/2026-09-04-v11-controlled-comparison.md). Its opening “fresh runs remain v10” statement is historical and superseded by v13.

### Saved validation results, useful for locating checkpoints

All values in this table are **means on 32 reused validation games**. “Best” means the highest recorded validation mean in that run, not proven best generalisation. Run histories can be inherited through forks; do not count their initial thousands of games as independent retraining.

| Run under `runs/` | Version / latest age | Latest mean | Best recorded mean (age) |
| --- | --- | ---: | ---: |
| `experiment-20260903-225255-v7_new` | v7 / 6,000 | 26,003 | 29,374 (5,600) |
| **`experiment-20260904-154307_new`** | **user-selected v8 / 7,500** | **31,677** | **31,677 (7,500)** |
| `ab-v8-9582-plus2000` | v8 / 11,582 | 28,537 | 32,818 (9,300, inherited history) |
| `ab-v11-9582-plus2000` | v11 / 11,582 | 28,876 | 34,286 (9,800) |
| `experiment-20260904-181358_v9` | v9 / 1,400 | 16,677 | 20,262 (1,200) |
| `experiment-20260904-185117_v10` | v10 / 2,000 | 16,639 | 19,761 (1,525) |
| `experiment-20260905-125350_v12` | v12 / 3,279 | 10,511 | 11,835 (3,200) |
| `experiment-20260906-232943_v13` | v13 / 1,000 | 4,846 | 5,217 (800) |

At 1,000 games, the saved v8/v12/v13 runs had validation means **13,035 / 7,218 / 4,846**. Different training/validation seeds and single trajectories prevent a clean causal version comparison, but v13's weaker performance cannot be explained only by comparing it to a much older v8 model.

Do not repeat the oversimplification “v9 was always worse than v8.” The historical independent 200-game comparison at age 1,400 put v9 at **16,976** versus v8 **15,135**, while v9 had clearly declined from its own 1,200-game peak and had a reproduced damaging update. The user preferred v8 for the overall trajectory and stability. See [v9 review](docs/analysis/2026-09-04-v9-1400-review.md).

V8 lineage retained on disk:

- Original selected run: `experiment-20260904-154307_new` (7,500 games).
- Review-disabled fork: `experiment-20260904-154307_new-fast-20260904-202843-631` (8,582).
- Review-enabled continuation: `experiment-20260904-154307_new-fast-20260904-202843-631-reviews-20260904-210508-997` (9,582).
- Later comparison branches: `ab-v8-9582-plus2000` and `ab-v11-9582-plus2000` (11,582).

**Do not silently substitute the later v8 descendant for the model the user selected.** Both are available, but the reproduced simulation depends on the original 7,500-game model.

The 32-seed selector overfit its reused validation set. V11's “best” game-9,800 checkpoint averaged 29,010 on the independent 2,000-seed audit, whereas its final checkpoint averaged 29,768. `latest.model`, `best.model` and archived checkpoints are different concepts. Selecting a checkpoint from past results is not an independent evaluation.

## 5. Short analysis: why the strong models may work better

**Established:** the v8/v11 family plays substantially better in the saved experiments than v12/v13. V8 also has very inflated estimates, so inaccurate absolute predictions alone do not explain weak play. A common offset added to every action cannot change their order; move-dependent errors and harmful updates can.

**Concrete code difference:** v8 includes explicit observations of what happened to each original tile: corner/edge transitions, distance moved, merging, and counts of neighbour stage relationships before versus after the slide. It also has many board facts and separate observations for all four imagined second directions. V12/v13 replaced this with a shared resulting-board scorer, a few transition terms and a selected second-board difference. They do not retain equivalent explicit tile-movement/neighbour-change tables.

**Plausible explanation, not isolated causal proof:** those v8 observations make it easier for this limited additive learner to associate a move's effects with later score. V13 must reconstruct more of this through shared board factors. The rewrite changed information sharing, feature units, reference conventions, preview fitting and update geometry together. It was not just renaming or simplifying the UI. We have not established which differences explain how much of the score gap.

This does not mean a full board-state value model inherently needs movement-history features. The issue is the capacity/generalisation of our particular compact additive representation. UI explanations showing before/after differences do not by themselves create dedicated learned change factors.

**Measured v13 concern:** many broad base contributions rise while score stays nearly flat. The new size effects are not simply exploding positively; several become more negative. Direct preview additions explain only a small part of the observed numerical rise. Bootstrap feedback and shared-feature interference remain plausible contributors, but “prediction inflation caused all bad moves” has not been demonstrated.

**Important communication correction:** previous assistant replies initially overemphasised calibration and treated a cleaner vocabulary as though it would preserve v8's useful capabilities. Regression tests prove specified mechanics and invariants, not improved playing strength. Do not repeat that mistake or promise convergence/monotonic progress.

## 6. What the current learner actually does

Common v8/v11/v12/v13 training backbone:

- A policy is frozen during each played game. After it ends, real moves are added to replay and mixed updates occur.
- Recent replay capacity: **32,768 transitions**. Lifetime reservoir: **131,072 transitions**.
- Usually **32 samples per batch**, approximately **one batch per eight played moves**. Most samples alternate recent/lifetime sources; per-game diversification attempts prevent excessive concentration.
- Ordinary target: **actual score earned by the move + delayed estimate of the next chosen move**. Discount is 1. Score-unit conversion is 256, not a strategic discount.
- Online values choose the next action; delayed values supply its continuation estimate. The delayed estimator synchronizes every **128 updates** (also at the first update), using incremental changed-entry copying where applicable.
- Up to two slots revisit event/preparation sequences, horizon at most **16 moves**. Sequence backups use a 0.9 trace factor and stop when recorded actions disagree with today's greedy choice; this is not discounting the total-score objective.
- V11/v12/v13 use one direct-event slot and one preparation slot, and stop preparation across recorded exploratory decisions. V8 retains its saved older event sampling.
- Shared updates use exposure-dependent learning rates with a nonzero floor, feature normalization and a whole-batch prediction-change bound. These do not guarantee that an entire game's accumulated effect is small or that other updates cannot undo a correction.
- Greedy simulation/evaluation has no deliberate exploration; randomness still comes from new tiles and tied action choices.

**Critical expectation mismatch:** v8/v11/v12/v13 do not automatically lower all earlier moves because the completed game's total is below average. The final score builds actual per-move rewards and review measurements, but most learning targets still use estimated continuation values. Endings and short traces must propagate corrections backwards. `OutcomeReview` records diagnostics; it is not the current algorithm's full-game punishment/reward system. V9/v10 did add actual-return targets, with different limitations below.

Exploration schedule currently in code:

- WARMUP until the episode starts with at least **99,000 observed moves**, not a fixed number of games. Its random probability decreases with move count toward 1%.
- Afterwards: **70% NONE, 15% LIGHT, 15% LATE** episode assignments.
- LIGHT uses individual random opportunities around 1/30 per move with a budget. LATE starts at 55–85% of expected game length and spends a bounded budget probabilistically.
- LIGHT/LATE do not force bursts; at most two consecutive exploratory selections. WARMUP is a separate schedule and can have longer random streaks.
- New training runs default to fresh random root seeds. Each training game has its own seed. Resume restores RNG states. Evaluation uses separate fixed streams. GUI simulation resets use the selected fixed game seed.

## 7. Versions and implementation map

| Version/family | Main distinction |
| --- | --- |
| Original project / neural prototype | Old unfinished ranking experiments were replaced. A custom Java neural baseline remains optional; it is not the active v8/v13 learner. |
| v4-era outcome learning | Completed-game updates could produce major policy collapses; retired. |
| v5 | Diversified recent/lifetime replay and more conservative shared updates. |
| v6 | Relative relationships, explicit movement/neighbour changes, line/square patterns. |
| v7 | Outcome/event replay and programmed terminal bound; historical models retain their mode. |
| v8 | Lightweight preview and exploration groups; fixed terminal bound off by default. Strong established family. |
| v9 | Direct events/exploration boundaries plus actual-return feedback from new NONE games. One long game could dominate many updates. |
| v10 | Caps actual-return feedback at 32 samples per eligible game across up to eight existing batches. Fixes a reproduced v9 concentration problem, not proven general superiority. |
| v11 | Applies direct events/exploration boundaries to v8 without actual-return feedback or representation rewrite. Explicit experimental fork, not a forced conversion. |
| v12 | Shared relative board tables and learned bounded two-slide difference; no whole-game return targets. |
| Contextual v12 | Experimental internal vocabulary 2: splits simple-neighbour entries into eight space/mobility contexts, preserves initial predictions. |
| v13 | Shared base-plus-numeric-size factors, counting/reference changes and corrected one-spawn preview risks. Fresh-run default, currently postponed by user. |

Key files:

| Area | Files |
| --- | --- |
| Rules, immutable exponent board, spawns | `src/main/java/game/Board.java`, `Direction.java`, `RandomSource.java` |
| CLI | `src/main/java/game/Main.java` |
| Version routing, action selection, targets/replay updates | `src/main/java/learning/Learner.java` |
| v8/v11 named curves and relative action features | `BoardFacts.java`, `AdditiveModel.java`, `RelationalModel.java` |
| v8/v11 lightweight continuation observations | `PreviewModel.java` |
| v12/v13 scorer, gradients, trust, serialization | `RelativeModel.java` |
| Legacy relative features and vocabulary/cache routing | `RelativeFeatures.java` |
| v13 weighted inputs and reference arrangements | `SizedFeatures.java` |
| Exact one-spawn legality / original-pair disruption | `SpawnPreview.java` |
| Replay and exploration | `StableReplayBuffer.java`, `EventReplay.java`, `OutcomeReplay.java`, `ExplorationSchedule.java`, `ScoreFeedback.java` |
| Explainability | `MoveExplanation.java`, `RankingCatalog.java`; `training/RankingReport.java` |
| Training, persistence, CSV exports | `src/main/java/training/Trainer.java`, `TrainingState.java`, `Checkpoint.java`, `ResultsExport.java` |
| Review and fixed diagnostic examples | `OutcomeReview.java`, `LearningInsights.java` |
| Desktop | `src/main/java/ui/Workbench.java`, `ExplanationPanel.java`, `RankingsPanel.java` |
| Tests | `src/test/java/checks/RegressionSuite.java`, `src/test/java/learning/*Checks.java` |

### v12/v13 preview and v13 size details

`Q(move) = B(first slide) + T(first slide) + trust × [B(second slide) − B(first slide)]`

The same B scores both boards. Trust is learned, starts at zero and stays between 0 and 1. The entire second board value is not added twice. The second slide omits the intervening spawn, is only decision information, and never enters replay as an actual played move. Real next-turn decisions use the actual spawned board.

V13 local contribution:

`base + sizeCoefficient × largestInvolvedTile / 256`

Both coefficients start at zero and can acquire either sign. No per-absolute-tile copies of relationship tables. Interior is the position reference; both-interior is the pair-position reference. Rings/lines/squares use canonical sorted arrangements of the same contents as zero references. Adjacent occupied pairs count once; adjacent equal pairs are excluded from the separate access family. These conventions do not make all families independent or uniquely causal.

V13 computes exact one-spawn probabilities that a next direction is illegal and that an intended pair of original tiles no longer merges together. A spawned matching tile can steal a planned merge even outside its gap. The calculation uses small legality checks and only the affected line for pair disruption; it does not rank a deeper tree of spawn boards. Certainly impossible continuations are excluded. Remaining risks condition learned trust (16-width bins plus zero); trust itself is not a probability.

Persistence: v13 uses outer checkpoint format **13**, internal relative vocabulary **3**. V12/v12-contextual use outer format **12**, vocabularies **1/2**. Earlier learner saves use the legacy format-11 path. Saved weights, optimizer exposure, delayed estimator, replay, RNGs and histories are retained. Earlier application builds cannot necessarily read new formats. Fresh v12/v13 models did not inherit old trained knowledge.

Last reported full v13 regression run: **122,979 checks passed**, including random-equivalent initial play, exact risks against independent game traces, weighted updates, explanations, symmetry, persistence/resume and UI rendering. This was historical validation, not rerun for this handover and not evidence that v13 plays better.

## 8. Prior investigations — do not repeat blindly

### V9 single-game dominance and v10 mitigation

V9 drew 1,196 overlapping actual-return samples from one 51,876-point NONE game. A reproduced update changed many move preferences and reduced a frozen 200-game mean from 18,638 to 11,985. V10's 32-sample cap produced 18,983 in that targeted check. This established a particular update problem and mitigation, not long-run success. [Details](docs/analysis/2026-09-04-v10-testing.md).

### Broad ceiling probes, rejected or not promoted

Slower target synchronization, lambda-return samples, broad actual-return fitting, aggressive fitting of rollout action comparisons and additional stage-conditioned relationship tables did not establish stronger play. Some improved absolute calibration while substantially damaging scores; the stage expansion added substantial observed runtime. Do not propose these as untried obvious fixes. [Historical ceiling investigation](docs/analysis/2026-09-05-learning-ceiling.md).

That document's final state-baseline/centred-preference experiment is marked “Pending,” but saved artifacts show the continuation completed: `target/ceiling-probe/dueling/batch-250.csv` contains 256 scores averaging **26,141.9**, versus **29,634** before continuation. No promoted candidate resulted. Experimental `target/` model files may depend on temporary experimental implementations; do not assume normal checkpoints just because an old summary identifies v11. There is no active pending experiment to resume automatically.

### V12 terminal interference

At saved games 3,000→3,100, terminal overprediction rose by 427 points; the simple neighbour family contributed +617 while risk/space/preview terms corrected downwards. In a separate bounded 128-batch replay trace, only 14/4,096 sampled records were immediate endings. Other samples raised fixed terminal probes by +483, ending samples lowered them by −455, and the actual combined change was +21 (bounds/nonlinearities make effects nonadditive). This demonstrates interference, not a complete explanation of the historical score decline. [Trace](docs/analysis/2026-09-06-v12-update-interference.md).

### Contextual-neighbour experiment

Two arms each trained 500 games from v12 game 3,000. On the same 200 evaluation seeds, final means were **10,609** for unchanged v12 and **10,869** for contextual. Difference **+260**, interval approximately **[−594, +1,114]**. Contextual terminal error was about 27% lower, but its midpoint advantage disappeared. Cost per training move differed by about +0.86% in the controlled learner timings. Not promoted as a stronger model; context was later incorporated into v13's new design. Checkpoints: `runs/experiment-20260906-contextual-neighbours/{v12,contextual}/`. [Results](docs/analysis/2026-09-06-contextual-neighbours-results.md).

### Representation audit before v13

1. Certain differently scaled boards had identical v12 features and predictions, despite different known finite-horizon score outcomes. This proves information loss, not that whole-game values should always double.
2. Position/neighbour coefficient shifts could cancel exactly: 996 changed coefficients left predictions unchanged to numerical precision. Individual coefficients are not uniquely causal strategy values.
3. On 802 candidate first moves in selected highlights, 97 chosen imagined continuations were impossible after every actual spawn; all had zero merge-gap exposure. Gap occupancy was not slide-failure probability.

Four small 64-game frozen screens did not establish a score gain from filtering impossible previews/restoring earlier trust. V13 fixed these representational/physical issues, but stronger learning remained to be demonstrated. [Audit](docs/analysis/2026-09-06-ranking-assumptions-results.md).

### V13 user's first 1,000 games

Run `experiment-20260906-232943_v13`; warmup ended after game 587. The user noticed deterioration around 660. No algorithm/session switch occurred there. Scores largely plateaued while predictions rose:

| Checkpoint | Opening prediction in recent NONE games | Actual mean NONE score | Final-move prediction | Final-move actual reward |
| --- | ---: | ---: | ---: | ---: |
| 600 | 6,053 | 4,343 | 1,760 | 6 |
| 700 | 7,448 | 4,322 | 2,190 | 5 |
| 800 | 10,463 | 4,215 | 2,751 | 4 |
| 1,000 | 16,923 | 4,531 | 3,784 | 10 |

The samples contain 11, 82, 100 and 100 recent NONE games, respectively. On the same 246 selected positions, mean predicted value rose 5,989→14,829 from checkpoints 600→1,000. Most increase came from baseline/neighbour/other base terms; direct preview growth was only +330 and several size effects moved negatively. Do not interpret the average risk-table contribution as the coefficient for 100% risk. [Full analysis](docs/analysis/2026-09-06-v13-first-1000.md).

### Speed experiment

Disabling future review recording and parallelizing frozen evaluation did not improve the user's overall 1,000-game training runtime. The normal workflow was reverted; both forks remain. Review recording is diagnostic and separate from replay learning. Do not claim the “fast” folder is a faster/better learner. [Timings and rollback](docs/analysis/2026-09-04-speed-options.md).

## 9. Last simulation: exact facts and limits

User-confirmed seed **2026**, selected v8 original `latest.model`, score **36,404**, 1,896 moves. Simulation uses spawn seed 2026 and action seed `2026 ^ 91`. One action RNG selection per board is cached by the UI. Reproduce that sequence exactly, rather than calling action selection repeatedly during explanation.

The UI currently does **not** save simulation trajectories. The model path/hash, seed and final score are needed to identify a replay. Resetting with the same seed/model repeats the game. If the user changes model, trains further, changes seed or manually intervenes, do not assume the previous reconstruction still applies.

- Move **1,841** dislodged the large corner tiles, but LEFT was the only legal move.
- Move **1,876** voluntarily chose LEFT over corner-preserving alternatives. It valued LEFT about 2,154 above RIGHT. A bounded diagnostic used 32 frozen continuations per possible first move. RIGHT averaged 12,151 additional points, LEFT 11,051, with large uncertainty; no clearly better choice was established. The actual continuation earned only 180 more points. This is not proof of a mistake or proof that all later losses were due only to chance.
- Move **1,895**, bottom row `[2048, 1024, 2, 2]`: only LEFT/RIGHT legal, both earn 4. RIGHT produces `[empty, 2048, 1024, 4]`; its 90%-probability 2 spawn matches a 2 above and permits a next move. LEFT retains the corner but produces `[2048, 1024, 4, empty]`; only the 10%-probability 4 spawn permits a next merge. Thus chosen RIGHT has **10% immediate death risk**, LEFT **90%**. The model's position term penalised the corner loss by ~825, outweighed by survival-related terms.
- Move **1,896**: only UP/DOWN legal; **either dies with a spawned 2 (90%) and survives with a 4 (10%)**. The actual spawn was 2. Changing that final decision would not have saved this continuation. A 4 allows at least another move; substantial recovery was not established.

Do not summarise this as “no mistakes occurred” or “the game was doomed regardless of spawns.” The final corner departure was reasonable; the actual last spawn was fatal under either legal move. Earlier globally optimal play remains unknown.

Report: [simulation audit](docs/analysis/2026-10-11-v8-simulation-2026.md). Helper: `tools/analysis/SimulationGameAudit.java`. Passing move `1876` as a detail argument also runs its 128 bounded continuation branches; avoid accidentally rerunning those when only reading the report. Raw output is under `target/simulation-2026-details.txt`.

## 10. Known issues, limits and possible next work

Confirmed documentation/UI inconsistencies, **not fixed by this handover**:

- Window title in `Workbench.show` says **v11** regardless of loaded learner.
- `ResultsExport` labels every relative learner “Version 12” in one line and prints `RELATIVE_GUIDE`, including for v13. Some v8 generic summary prose also describes legacy terminal bounds even when saved options show `terminalBound=false`.
- Historical design/experiment documents describe the default at their date. Use current `Learner` routing, the loaded learner's `learningMethod()`, and saved options rather than generic titles/prose.

Open technical questions:

- Which removed/altered v8 observations actually account for v13's weaker move rankings? Restoring targeted relative movement/neighbour-change observations is a **proposal**, not a proven fix or implemented v14.
- How can outcome/ending corrections reliably affect earlier preferences without overwriting good rankings? Previous actual-return and calibration-only fixes show this needs care.
- How much prediction inflation is harmless shared offset versus move-dependent error? Compare legal-action differences, known tactical mistakes and actual continuation outcomes, not only mean error.
- Can checkpoint selection be made less sensitive to repeatedly reused 32-seed results?
- Can explanation references avoid misleading “corner is worth X” claims despite correlated/overlapping factors?
- V13's numeric size response is linear per relationship. Its fixed reference arrangements and changed feature normalization are modelling choices, not established universally correct credit assignment.

If the user returns to model development, keep a strong v8 checkpoint as the reference, state one concrete hypothesis, preserve source models, make small mechanism checks first, and agree on a bounded comparison before a lengthy training run. Do not remove all previews or add strategic rewards merely because an absolute prediction is wrong. No such work is requested by this handover.

## 11. Evidence navigation and checkpoint identities

Run contents:

- `latest.model`: full latest resumable training state; `best.model`: selected by fixed validation mean.
- `checkpoints/game-XXXXXXX.model`: archived snapshots where available.
- `games.csv`: scores, moves, loss, seeds and exploration groups.
- `evaluations.csv`, `evaluation-scores.csv`: frozen validation summaries and individual scores.
- `score-accuracy.csv`: recent NONE-game predicted/actual remaining-score measurements where supported.
- `game-reviews.csv`, `review-moves.csv`: selected diagnostic observations, not an unbiased full move dataset.
- `learning-insights.csv`: fixed example-board explanations; those examples never train the model.
- `summary.txt`: convenient overview, subject to the stale generic labels noted above.

Primary design references: [README](README.md), [v13](docs/V13-SIZED-RELATIONSHIPS.md), [v12](docs/V12-RELATIVE-MODEL.md), [vocabulary](docs/VOCABULARY.md), [historical validation](docs/VALIDATION.md). Historical analyses are under `docs/analysis/`; `tools/analysis/` contains their helpers. Some older experiments live under ignored `target/`; preserve useful artifacts, but do not assume every temporary experimental class remains reproducible with today's application.

Read-only SHA-256 identities verified on 8 December 2026 (they will change after legitimate continued training):

| Checkpoint | SHA-256 |
| --- | --- |
| `runs/experiment-20260904-154307_new/latest.model` | `33F6173839A1EBACB5A9303BFCD8CBAF81A96BBB5035CAED8A757BADAD34DA07` |
| `runs/ab-v8-9582-plus2000/latest.model` | `392461D8E4813D12B774F1FEA8CFFCD91E4907E35B328B72CD06E1BEC41199E5` |
| `runs/ab-v11-9582-plus2000/latest.model` | `30B9913A629451A6916E97C28789F2F5FEB22965BC7AA0B5166B999D02E864AE` |
| `runs/experiment-20260906-232943_v13/latest.model` | `5DF8D5A0B12A4CF43791CAFA2E4466CBBBD72EA8BA1A29F69D45CCEA876BA89A` |

This document is the current conversation handover; source files and reproducible saved evidence take precedence over older conversational guesses. Recheck state before future changes rather than assuming an app session or background process from this conversation is still running.
