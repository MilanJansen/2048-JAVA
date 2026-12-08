# 2048 Learning Lab: prototype design

## Current versions: v10 fresh runs and the optional v11 v8 revision

Fresh interpretable runs use v10, which retains the v9 design below but limits actual-return feedback to 32 samples from each eligible NONE game, spread across at most eight existing optimizer batches. Long games therefore cannot give one outcome unbounded influence.

V11 is an explicit fork for trained v8 checkpoints. It enables direct event selection and exploration-safe sequence boundaries while leaving complete-game return targets disabled. Of the two existing event slots in a batch, the first requests the retained event move itself and the second retains preparation sampling. A random decision can begin a new segment and teach from its real transition, but it cannot appear later in a sequence backing up an earlier learned-policy decision. The fork copies the weights, activation counts, replay, random generators, histories, and optimizer progress exactly; only the feedback/replay mode and new counters change. It adds no optimizer batch, reward, terminal penalty, or fixed strategy rule.

V11 is intentionally optional. In the first controlled 1,000-game continuation it sharply reduced inflated end-position estimates and did not slow training, but its 500-game common-seed score differences from v8 were inconclusive. See the [controlled comparison](analysis/2026-09-04-v11-controlled-comparison.md).

## Version 9 foundation

Version 9 keeps v8's learned board representation, undiscounted official-score objective, delayed estimator, optimizer and exploration schedule. No new strategy reward, death penalty, fixed terminal ceiling or spawn-averaged target is added. Fresh runs enable both changes below; old models are not automatically converted.

At completion, a game qualifies for observed-return feedback only if the active scheduler assigned NONE, recorded zero exploratory selections, and every supplied decision has nonexploratory provenance and a finite prediction recorded during play. The playing policy is unchanged within the game. For up to four slots of the existing 32-example batch, samples are drawn from four chronological strata of that just-completed trajectory. The target is `(final score - score before the selected move) / 256`, with no estimated continuation. It therefore includes the selected move's earned points. These targets expire after the game's existing learning batches. LIGHT, LATE and warmup games never qualify, even if an exploratory group's actual random budget was unused. Missing provenance also cannot qualify. Other batches continue to learn from ordinary recent/lifetime transitions and events.

The event slots now alternate direct-event and preparation selection. A direct draw from an event bucket starts at its final move; its target is that move's observed reward plus delayed continuation when there is one. Preparation draws retain the earlier bounded sequence target. Both use the existing recent/event mixture and importance weights. Errors still update shared parameters through one bounded mixed gradient; there are no additional optimizer batches or enlarged update bounds.

For v9, replay trajectories are split before every recorded exploratory decision. A random decision may be the first move in a sequence; its earned points and following normal moves remain learnable. It cannot be included as a later move in a backup for an earlier decision. Event windows are cropped at the same boundaries before being stored. The existing current-policy trace cuts still apply within each segment. Unknown provenance is conservatively split into one-step segments. Segmentation is persisted in the sequence contents, so saving and loading cannot reconnect those paths. Recent storage retains at most 128 segments and 65,536 moves; event storage retains its existing limits. This can change which segments remain recent; the ordinary lifetime transition reservoir is unchanged.

Observed-score diagnostics retain at most 100 NONE-game readings and cumulative counts. Predictions are recorded before the game-boundary updates. Each reading holds mean prediction, mean realized remaining score, absolute error, opening prediction/final score, and final-move prediction/reward. The UI weights these games equally and distinguishes them from replay-target errors, which may use estimated continuation. `score-accuracy.csv` exports the retained readings. More accurate values do not by themselves establish stronger play.

Checkpoint format 10 adds a v9 presence flag and the feedback metadata after the modern learner's existing fields. No old whole-game return targets are retained. Existing v9 runs resume exactly, while fresh runs have zero learned parameters. Runtime additions are linear bookkeeping over the current trajectory and constant-sized diagnostics; selected return samples avoid continuation evaluation. Expensive explanation strings remain outside headless move selection.

## Version 8 foundation

New interpretable runs use learned lightweight preview, event-window replay, and episode-level exploration schedules. The implementation keeps the previous additive/relational parameters and joint update bound. New preview parameters are jointly trained against the same real score target; the target is not spawn-averaged. The default no longer applies the v7 programmed terminal ceiling. Each option can be independently selected on new runs/upgrades using `--preview`, `--events`, `--exploration-groups`, and `--terminal-bound` (defaults on/on/on/off), and is persisted for resume.

Exploration uses a separate saved random generator. Before 99,000 observed moves the warmup follows the old decreasing rate. Subsequent episodes draw NONE/LIGHT/LATE with probabilities 70%/15%/15%. The last 100 game lengths set an exploration budget of ceil(mean length / 30) for exploratory groups. LIGHT uses a 1/30 per-move probability up to that budget. LATE randomly activates between 55% and 85% of the mean length, then makes individual random choices with probability min(0.5, budget / remaining expected length). In both LIGHT and LATE a second consecutive random choice is possible by chance; a third is blocked and the counter resets after that learned-policy move. There are no forced bursts. Early endings do not force remaining random selections. Actual rates differ with lengths and unused budgets; assignment is a schedule, not a promised exact 1% outcome. This revises the initial v8 burst experiment following the user's preference for predominantly isolated random moves.

Event replay retains up to 65,536 recent trajectory moves and up to 16 buckets of 256 lifetime event windows (each at most 16 moves). Buckets 0/1 contain negative/positive one-step target errors; buckets 2..15 represent logarithmic official reward scales, with the upper bucket including gains >=8,192. Reservoir replacement operates independently within each bucket. A game contributes at most eight nonoverlapping windows. Four score peaks and up to 32 evenly spaced actual positions are checked at game completion; the strongest positive/negative candidate errors complement the reward peaks. This bounded scan does not re-evaluate all historical experience.

Two slots of each 32-example batch use sequence replay. Once events exist, 75% of those draws select a nonempty event bucket uniformly, then a window with a 50/50 uniform/priority mixture; the other 25% use recent trajectories. A window start is among its first four positions, keeping its anchor within the 16-step horizon. Priority is 1 + min(4, abs(target error) / 16) in the learner's score/256 units and is refreshed when sampled. Importance correction is relative to uniform windows **within the chosen bucket**. Equal-bucket sampling and stratified retention deliberately emphasize rare score scales; this is not uniform lifetime weighting or an unbiased estimate of that distribution. The common stable update limit and ordinary 30 recent/lifetime transition samples remain intact.

The same combined first-action ranking is used in decisions, target selection, sequence trace cuts, evaluation, and simulation. Facts are cached; learned predictions are not cached across updates. The current decision's prediction is reused for review recording. The UI and exports distinguish conditional preview facts, learned contributions, actual exploration, and replay target errors; the latter can contain bootstrapped estimates and are not a calibrated final-score distribution.

Checkpoint format 8 added the new model module, replay/scheduler state and settings, target-error counters, per-game exploration reports, and a preview contribution group in insight history. Format 9 distinguishes the new consecutive-choice counter from the old pending-burst counter. Loading an existing v8 run keeps its learned values and history and cancels pending forced burst moves; subsequent games use the revised schedule. The learner remains v8. Earlier insight records load with a zero preview contribution. The explicit upgrade forks a v6/v7 relational model, preserves learned weights and recent/lifetime replay, imports old trajectories within the new recent capacity, and initializes new preview contributions to zero. It re-evaluates the changed policy before continued training. Earlier learner versions remain playable and resumable under their original algorithms.

The following sections describe the underlying architecture and historical learner versions. See [the v8 vocabulary](VOCABULARY.md#lightweight-preview-in-version-8) and [validation](VALIDATION.md) for the current measurements.

## Objective and rules

Maximize expected final official game score. Each reward is the official score increase divided by 256 for numerical conditioning. Gamma is 1: later points count equally. There are no bonuses for survival, space, corners, tile size, directions or low uncertainty. Games continue beyond 2048 until no legal moves remain.

The immutable board implements movement, merges, scoring and spawning without Swing dependencies. Every legal move adds a tile at a uniformly chosen empty cell: 2 with probability 0.9, otherwise 4. No-op directions are excluded. Each game has a separate seeded RNG.

New runs choose a fresh root seed by default. The desktop's "Random each run" option draws one on each Start new run action; the command line does so when `--seed` is omitted or set to `random`. An explicit number reproduces a run. Fresh root seeds come from Java's `ThreadLocalRandom`; game seeds, exploration and replay still use the saved deterministic generators. The root seed is displayed and saved. Each episode draws the next seed from `gameRandom`, so a fixed root does not mean identical games. Resume restores the generators and continues with new game seeds rather than restarting the sequence. Evaluation and simulation use separate RNGs as described below.

Movement traces and simulation use the same merge implementation. Deterministic spawn enumeration uses the same probabilities as actual spawning and never consults or advances an RNG. Facts cannot inspect the actual future random tile.

## Two learners

New runs default to **Interpretable ranking** with the version-7 outcome replay path and the version-6 relational representation. The original custom neural implementation remains available as a legacy **Neural baseline**. Both use Java's standard library, official score feedback and legal random exploration, but their replay and update rules differ.

| Version-7 relational interpretable setting | Value |
| --- | --- |
| Objective | Undiscounted official game points |
| Reward scaling | Score delta / 256 |
| Exploration | Epsilon falls from 1 to 0.01 over 99,000 observed moves; legacy modes retain their 5% floor |
| Replay | 32,768 recent transitions plus a 131,072-entry uniform lifetime reservoir |
| Training | At game end, one mixed batch of 32 per eight observed moves |
| Batch diversity | 30 alternating recent/lifetime samples with practical per-game limits, plus 2 outcome sequence samples |
| Delayed estimator | Copy online curves and relational tables after the first update and every 128 updates |
| Selection | Online estimator chooses the next legal action; delayed estimator supplies its target value |
| Terminal target | Immediate reward only |
| Ties | Uniform random among highest legal estimates |

A sampled one-step transition has target `reward + delayed(nextBoard, onlineBestAction)`. Repeated updates propagate later score information to earlier decisions. Replay permits multiple updates from one experience, while the reservoir represents older games. Raw regression targets and learned weights are not clipped positive. Version 7 bounds known-terminal predictions as described below. Legacy version-1 through version-4 checkpoints retain their 8,192-transition replay, batches of 16 and hard target copy every 250 updates.

### Interpretable ranking

The value of an action is:

```text
learned baseline
+ sum of learned value-curve contributions
+ sum of learned interaction-table contributions
+ sum of learned relational-pattern contributions
```

All weights start at zero, including the curve for immediate points. There is no fixed score addend in action selection. Every legal move initially has the same estimate, so selection is uniform random. The learned value estimates all remaining points, including the current move. Actual score gains appear in temporal-difference targets as feedback, not as an automatic preference during selection. A move with fewer immediate points can be preferred when its learned total return is higher.

A fixed vocabulary describes the board after sliding and merging, before spawning, plus the movement that produced it and the exact next-tile distribution. It includes space, legal directions, merges, equal-tile separation, neighbours, positions, counts, merge destinations, movement, line ordering and spawn effects. See [VOCABULARY.md](VOCABULARY.md) for exact definitions.

Each scalar measurement has a learned table. Fractional measurements interpolate between adjacent entries, giving piecewise-linear curves. Tile values use exact integer exponents 0..62. Counts use integer entries. Probabilities have knots at 0%, 10%, ..., 100%; exact observed probabilities remain visible in explanations. Score-related measurements use log2(1 + points) for their table coordinates. This representation does not transform the reward.

Explicit bilinear interactions model:
- Empty-cell count with number of available directions.
- Tile value with nearest equal-tile separation, separately at each of the 16 positions.
- Available merge count with the probability of a merge after spawning, for each of the four directions.

The unchanged base has 232 scalar measurements, 21 interaction tables and 12,995 parameters per estimator. Version 6 adds eight sparse relational families: relative-value/border and absolute-value/border tables, local neighbour patterns, per-tile position changes, per-tile neighbour changes, absolute and relative four-cell line patterns, and two-by-two patterns. Their entries share across rotations/reflections. They supplement all existing measurements, including spawn effects; they do not remove or relabel old facts. No weight signs or monotonicity constraints are prescribed.

Version 6 jointly fits the full prediction with squared score error. Each example's gradient is normalized by 254 base terms plus the squared norm of its relational activation counts, and averaged over the batch. Repeated occurrences of one pattern are counted correctly in that norm. Each parameter's step size is `max(0.02, 0.20 / sqrt(1 + activation / 16384))`. Activation is accumulated optimizer usage, including replay, and does not measure independent evidence or statistical confidence. The slower decay and higher floor keep frequently used parameters adaptable.

After combining errors and applying parameter rates, one common scaling factor bounds the sum of absolute contribution changes on every batch example to at most eight scaled units (2,048 points). The complete vector is scaled together; no individual residual is clipped. A rare large downward error can therefore outweigh many small upward errors. This bound constrains that update's size on sampled examples, not total changes over a game or every unseen board. It does not guarantee calibration or monotonically increasing performance.

Version-5 checkpoints retain their original Huber threshold of 8, rate `max(0.004, 0.20 / sqrt(1 + activation / 1024))`, and 1% delayed-estimator blend. The plateau investigation found that clipping residuals individually could reverse the batch's average correction. These historical settings remain unchanged for exact resume, rather than silently altering existing runs. Older additive checkpoints retain their constant 0.15 step and threshold 4.

The online and delayed estimators share a bounded cache of base facts for up to 8,192 boards and relational features for up to 2,048 board/action pairs. These caches store neither predictions nor target values and are omitted from checkpoints. Relational tables retain up to four million learned entries per estimator without collisions or eviction. At that limit existing entries still update and unseen entries remain zero. Narratives are constructed only for explicit explanations; no per-move narrative or Swing rendering runs in the training loop.

Relational snapshots reuse target entries and synchronize a journal of changed keys. An entry is journaled at most once between synchronizations. Epochs detect another destination consuming the journal, a different source, or edits to the destination; those cases trigger a full synchronization. Journals are transient and a loaded model starts with a full copy. No weights, target timing, activation counts or random draws change for legacy learners. Immutable feature activation norms are cached after their first use.

### Known terminal boundary

Version 7 uses exact spawn enumeration already present in the vocabulary to determine whether **every** possible spawn after a move ends the game. In that case selection and delayed bootstrapping use `max(0, min(rawEstimate, immediatePoints / 256))`. This supplies the known zero-continuation boundary, without introducing a positive immediate-score addend: a fresh zero estimate remains zero. Partially terminal distributions do not receive this bound. The simulator appends an explicit rule-derived correction to every action explanation (zero where inapplicable), so contribution comparisons still sum exactly to the policy's estimates. Regression trains the underlying raw estimate on score feedback; the correction is not described as a learned weight.

Feature selection, finite representation and additive structure still impose assumptions. In particular, arbitrary interactions spanning many properties are not represented. Two boards can receive similar summaries despite having different long-term consequences.

### Neural baseline

The original network receives 16 cells, each encoded into 32 tile-exponent categories. It has 48 ReLU hidden units and four action outputs. Adam uses learning rate 0.0003, beta1 0.9, beta2 0.999 and epsilon 1e-8. Huber threshold is 1.

It has no explicit lookahead features or known-immediate-score term. Exponents 31 and above share a category. It remains a useful separate experimental baseline, but its weights cannot be faithfully translated into the named contributions of the interpretable learner.

## Completed-game consolidation and review

During play, a stable run records each board, action, score so far, prediction and whether exploration selected the move. At game end, consecutive entries become ordinary one-step transitions. Their reward is exactly the official score difference between those entries; the last transition uses the final score and is terminal. The complete trajectory is added to both replay stores before mixed training begins. There is no second Monte Carlo loss and no whole-episode optimizer pass.

The recent store is a ring containing 32,768 transitions. The lifetime store uses reservoir sampling: after seeing `n` transitions, each has the same probability of occupying one of its 131,072 slots. Each training batch alternates between those stores and limits repeated selections from one game. A just-finished game therefore contributes evidence but cannot fill a succession of same-outcome batches once history exists. The bounded reservoir represents the entire run without making checkpoints grow indefinitely.

`--review on` saves completed-game diagnostics; it does not enable a separate learning objective. The comparison baseline uses up to 100 preceding games, excluding the just-completed game. Outcome interest is `1 + min(4, abs(score - mean) / max(1, sampleStandardDeviation))` after ten earlier games and 1 during warm-up. Versions 5 and 6 use it for diagnostics only. Version 7 also uses this score deviation for outcome replay sampling; rewards remain official score differences.

Version 7 retains the latest 128 complete trajectories, with a total cap of 131,072 moves. A trajectory larger than the cap is omitted from sequence storage, while its transitions still enter the ordinary replay stores. Each full batch replaces two one-step examples with sequences sampled from these trajectories. Episode probability is `0.5/N + 0.5*priority/sum(priority)`; the starting move is uniform within that episode. Importance weight `1/(N*probability)` corrects priority bias relative to uniform episodes, not uniform transitions. This gives unusual games more frequent, smaller updates rather than multiplying their influence without a bound. Ordinary recent/lifetime transitions fill the other 30 slots. Sequence draws are independent; the ordinary sampler retains its practical per-game cap.

The sequence target is a truncated Watkins-style trace with lambda 0.9 and at most 16 moves. Writing `V(s)` for delayed evaluation of the online-selected greedy move, `Qd` for the delayed recorded-action estimate, its recurrence is `G(t) = reward(t) + V(next) + c * (G(t+1) - Qd(next, recordedNextAction))`. The coefficient is 0.9 when another step is inside the window and its recorded action is currently greedy, otherwise zero. Terminal continuation is zero. Forward accumulation stops immediately at a trace cut instead of computing unused later states. Gamma remains one; lambda mixes bootstrapped horizons rather than changing the score objective. No extra optimizer passes are added, and the existing activation rates and whole-batch update bound remain in force. This is a bounded heuristic with function approximation, not a convergence guarantee or proof that every move in an unusual game caused its outcome.

Before/after estimates are measured around that game's mixed replay updates. The recorded actual remainder is `finalScore - scoreBeforeMove`; this is a diagnostic comparison with the board-specific prediction, not the target assigned to that move. Shared parameters and samples from other games mean an individual estimate can move opposite to its own outcome error. Up to three examples from each end of the outcome-error distribution are retained without claiming causal blame.

Disabling review records still collects trajectories and trains the stable model. The desktop's **Fork and record reviews...** action preserves an older run while enabling records in a sibling folder. Version-4 and older checkpoints keep their original review setting and, when resumed, their original one-step/full-return hybrid behavior.

## Explanations

Simulation compares any two legal moves using the same terms and weights used by action selection. Every reason contains:
- A named observation for each move.
- Its contribution to the difference in predicted remaining score.
- A supporting or opposing sign relative to that comparison.

All contributions, including relational tables, account for the complete difference. New tile-level explanations follow the original tile through each candidate move, comparing its resulting value/location, neighbours, and movement directly. A merged result is counted once; both sources retain their own transition descriptions. The reason table has a selectable detail pane so long observations can be read. Small rounding differences in displayed rows are possible; internal sums are checked against predictions. Unchanged facts can be displayed on request. Both deterministic slide results are previewed before spawning.

Observations are exact game facts. Learned valuations are estimates, not guarantees, confidence intervals or proven causal explanations. Overlapping features share credit, so a single weight's sign is not a universal strategic rule. The interface reports what the model actually used, even when a learned preference is counterintuitive.

The displayed decision concerns the current board and the upcoming move. Simulation uses frozen estimates and chooses uniformly among exact highest-value ties. It caches that choice until the board or loaded learner changes: pausing, repainting and inspecting alternative explanations cannot reroll it. Ties are explained as random selection without inventing a learned preference. Neural playback displays numerical estimates and explicitly states that named contribution tables are unavailable.

## Learning overview

At each evaluation milestone, four fixed diagnostic boards are evaluated without learning or exploration. They never supply demonstrations, rewards or training examples. Each record retains:
- Training-game milestone and selected move, with ties identified from the retained estimates.
- Predicted remaining score for each legal direction.
- Contributions grouped by the agreed vocabulary and interaction families.

The overview uses identical boards across milestones. Users can select a board, milestone and alternative direction, inspect the grouped contrast, and plot each action's estimated advantage over the chosen alternative. A second chart mode shows absolute remaining-score estimates. Increasing estimates alone do not demonstrate improved gameplay: actual score evaluations are shown separately.

Each diagnostic board uses a fixed independent action RNG, keeping tied choices reproducible across milestones. CSV exports distinguish all highest estimates from the single action selected for comparison. The initial milestone records zero contributions and ties among all legal moves.

Detailed narratives are generated only in simulation or the `explain` command. Small diagnostic evaluations occur at milestones; there is no explanation-generation cost on every training step.

## Persistence

Checkpoint version 7 stores the learning method, model parameters, per-parameter activation counts, delayed estimator, recent and lifetime replay contents, reservoir state, all training RNGs, counters, settings, game/evaluation history and diagnostic milestones. Presence flags distinguish relational and outcome replay modes. Outcome trajectories, priorities, the prior-score window, sampling counters and upgrade boundary are persisted. Sparse entries are written in key order for deterministic round trips. Review summaries and examples remain part of the checkpoint. The additive vocabulary remains version 2, and the relational vocabulary is version 1.

Version 1 and 2 neural checkpoints and version 3 through 6 current-policy checkpoints load with their original learner, RNGs and learned weights. They can be played, resumed, or saved in version 7 without changing their update rule. Version 2 interpretable checkpoints used a fixed immediate-score contribution and continuation-value weights and require a fresh run. There is no implicit conversion between learning methods. The explicit **Upgrade v6 & continue...** action or `upgrade` command preserves the version-6 parameters, optimizer, replay and training RNGs in a new directory. It seeds outcome comparison statistics from prior scores and collects sequence replay from subsequent games. The boundary evaluation/insight is replaced with a measurement of the upgraded policy and best-model selection restarts there; earlier historical evaluations retain their original meaning. `upgrade.txt` records this boundary and source. Earlier additive or neural learners need a fresh run to select the relational representation.

The binary format is bounded, GZIP-compressed and contains no Java object deserialization. Writes replace files atomically where supported. The checkpoint is authoritative; CSVs are regenerated at saves. Diagnostic predictions/contributions are checked for finite values and arithmetic consistency when read.

Saving occurs at episode boundaries. Stop & Save, window close and Ctrl+C finish the current game before saving. Force-killing may lose games since the last checkpoint. A directory lock rejects concurrent writers; stale resumes are rejected after acquiring that lock. Forks use a separate run folder.

Regression checks compare serialized learner bytes, subsequent games and RNG progression across reload for both learners. Exact continuation is supported on the same runtime; floating-point results can vary across runtimes.

## Evaluation

Every milestone evaluates a frozen learner on the same separate validation seeds. Evaluation does not modify weights, replay or RNG state used for training. Training exploration, tied choices and replay sampling use the persisted learner RNG. Evaluation and simulation supply independent action RNGs. The random baseline uses the same game and action seeds as the evaluated model. For a zero-weight interpretable model, every choice and resulting game are therefore identical to that baseline; after learning, different choices can lead to different boards.

The score overview includes rolling training averages, validation means with approximate 95% mean intervals, random baseline, individual scores and tile distributions. Intervals describe within-evaluation sampling variability, not variation across independent training seeds.

`best.model` is selected by validation mean. Independent assessment uses a new seed set. The initial interpretable evaluation must equal the random baseline on matching seeds. In the first version-5 diagnostic, common-seed 500-game evaluations increased from 10,409 after 700 training games to 11,780 after 3,000, without the version-4 collapses. This is one training seed, not a performance guarantee. Historical and current records are retained in [VALIDATION.md](VALIDATION.md).

## Structure and scope

- `game`: immutable rules, movement traces, spawn enumeration, RNG and CLI.
- `learning`: vocabulary, additive curves, exact comparisons, neural baseline, replay and learning loop.
- `training`: episode runner, validation, fixed-board insights, checkpoints and exports.
- `training/OutcomeReview`: completed-game consolidation trigger and historical prediction/outcome measurements.
- `ui`: learning dashboard, milestone overview and simulation explanations.
- `src/test/java/checks`: rules, fact semantics, learning, explanation sums, legacy/current persistence and desktop checks.

Training uses one worker. Parallel rollout workers are a future extension. Changes to learning constants, table layout, feature meanings or RNG consumption require explicit checkpoint/vocabulary compatibility decisions.

The original unfinished ranking code remains in Git history.
