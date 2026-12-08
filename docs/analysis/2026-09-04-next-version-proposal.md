# Proposed next version: exploration, event replay, and short previews

Status: implemented as v8; see the [implementation and validation report](2026-09-04-v8-validation.md). This document records the original design recommendation, based on the user's latest discussion and the fresh 6,000-game v7 run. It supersedes the earlier audit's recommendation to add spawn-averaged training targets: the user declined that change.

## Recommended scope

Keep the explainable score-value learner, lifetime replay, delayed estimator, stable update limits, and incremental table copying. Add the following in independently measurable stages.

### 1. Exploration schedules chosen per game

- After an initial exploratory warmup, mix games with no random exploration, light exploration, and exploration concentrated later in play.
- Start a trial with 70% no-exploration games, 15% light-exploration games, and 15% later-exploration games. These are experimental settings, not an established optimum.
- Choose the group before play using a saved random generator. For later exploration, randomize its activation point using recent game lengths; it cannot know the eventual ending in advance. Keep some early exploration and avoid tying activation to a prescribed corner strategy or tile target.
- Use a bounded random-move budget, informed by recent move counts, to stay near the mature learner's current overall 1% exploration exposure. Measure the actual move-weighted rate: episode percentages do not guarantee a 1% rate when lengths differ or games end before activation. Do not force unused exploration onto the remaining moves.
- Test short exploration bursts followed by the normal policy. All training groups learn at the game boundary. Frozen evaluation remains separate and does not learn or explore.
- Save the group, activation point, actual exploratory decisions, budget, RNG state, and configuration for exact resume. Preserve the distinction between a random selection and a random selection that actually disagrees with the preferred action.

Cost: a small amount of per-game bookkeeping and a constant-time decision per move. It may change game lengths, which is separate from overhead per move.

### 2. Event-focused sequence replay

- Retain windows leading into large observed score gains and large positive/negative prediction errors. Final-score deviation is useful overview context, not the sign or magnitude of every move's update.
- A rare large reward warrants coverage, but an already accurately predicted event should not permanently dominate replay. Refresh priorities when sampled; retain a random component and opportunities to revisit older low-priority examples.
- Compare prediction with the score feedback for that state/action or short sequence. Full realized remaining score is a diagnostic, affected by future exploration and randomness. The current scalar model does not provide calibrated probabilities of a final score; do not label single games statistically unexpected on that basis alone.
- Keep the current 32-example batch and 16-move maximum sequence length initially. Direct the existing two sequence slots toward retained event windows instead of random locations in selected episodes. Preserve ordinary recent/lifetime coverage and trace cuts across recorded actions inconsistent with the current greedy policy.
- Partition the existing 131,072 trajectory-move capacity between recent complete trajectories and longer-lived event windows. A starting split of half each is reasonable to test. Deduplicate overlapping windows and limit the concentration from any one game. Keep meaningful links to predecessor moves while those moves are retained.
- Reuse residuals computed during normal learning, recorded predictions, and the completed-episode pass. Refresh a bounded number of stored priorities; never rescore the entire lifetime buffer after every game.
- Preserve conservative importance correction and update bounds initially. Recalculate sampling probabilities for the new event/window mixture, rather than retaining the old uniform-episode formula unchanged. Reserving samples for retained events deliberately changes training emphasis. Full within-pool correction does not make the overall event-retention scheme equivalent to uniform lifetime sampling.
- Defer additional partial importance correction or larger update multipliers until this sampling/retention change has been measured separately. No invented high-score bonus and no blanket punishment for low-scoring games.

Cost: bounded bookkeeping and priority maintenance, with the existing optimizer sample count and sequence horizon. Actual optimizer cost can still change as more sampled sequences reach the horizon; the old audit measured mean length 13.4 out of 16, so this is not an unbounded increase.

### 3. Compact two-move preview observations

- For each legal first move, inspect the deterministic board after sliding and up to four possible second slides without inserting an imagined spawn. At most 16 first/second direction pairs; no recursive tree.
- Retain the current board, intermediate changes, and conditional second-move opportunities. Endpoint differences alone omit the intermediate board where a spawn arrives.
- Add a compact set of numerical observations: possible next merges and their tile values, neighbour and arrangement changes, dependence on empty gaps, and alternative visible opportunities. Reuse existing next-slide and spawn-effect facts rather than duplicating them.
- For simple blocking events, calculate probabilities from distinct relevant empty squares. If either tile type blocks the event, the probability is blocking squares / empty squares. Where the tile value matters, use (0.9 * blocking squares for a 2 + 0.1 * blocking squares for a 4) / empty squares.
- Clearly define the event: preventing a particular original pair from merging is not always the same as preventing any merge or losing the corresponding score. Low tiles can create alternative merges. Do not add overlapping event probabilities as if they were independent.
- Simple geometry can avoid placement enumeration. For complex cascade or availability effects, reuse already-computed aggregate observations or omit the new measure until an affordable exact method exists. Do not label an approximation an exact probability.
- No new spawn-tree traversal and no repeated calls to the full learned evaluator at preview leaves. The existing evaluator itself expands immediate spawn effects; nesting it repeats substantial work.

Use one learned estimate for the actual first action, consisting of its current assessment plus a jointly trained adjustment from the preview observations. Do not add two complete remaining-score estimates or a fixed probability-times-tile-value penalty. Initialize new contributions at zero. Retain the same score-only training targets and train the combined estimate against actual transitions.

Apply the same combined ranking in training decisions, target selection, simulation, and evaluation. The second slide is hypothetical and is reconsidered after the real spawn. It never becomes a fabricated transition or reward. Facts used to choose the real first action may be stored or deterministically recomputed as inputs for its training example.

This is a small representation extension, not an immediate strength improvement for an unchanged frozen model. A continued v7 model can retain its existing weights while learning new contributions. Benchmarks must distinguish preview-off evaluation from the trained combined policy; toggling new features off later is a diagnostic, not a perfectly matched counterfactual baseline because shared weights may have adapted.

### 4. Explanations, measurements, and compatibility

- Simulation should distinguish certain first-slide effects, conditional next-slide possibilities, calculated obstruction probabilities, and learned contributions. Contributions must sum to the actual selection estimate; do not invent a causal story from a feature name.
- The learning overview should report exploration groups, actual exploration rate, positive/negative prediction errors, event replay counts/ages, frozen score distributions, large-tile frequency, calibration, and milliseconds per move. Keep expensive explanations out of headless training; render detailed text on demand.
- Reuse predictions already made for the current decision in review recording where practical. Cache deterministic preview facts, shared by online and delayed estimators, with a fixed size. Never reuse stale learned predictions across updates.
- Save new weights, replay metadata, scheduler state, and settings in a new versioned checkpoint. Preserve existing checkpoints and resume semantics; offer an explicit fork/upgrade with new contributions initialized to zero.
- The existing v7 guaranteed-terminal clamp is a hand-coded score ceiling. For a strict learn-only experimental version, recommend removing this override, while keeping the ordinary observed terminal target (earned score with no subsequent score). Preserve it in legacy v7 playback/resume. Measure this change separately: behavior may initially worsen. Do not silently retain it while describing every preference as learned.

## Changes not recommended in this iteration

- Spawn-averaged training targets, as declined by the user.
- Recursive multi-move spawn trees or full-model evaluations at every imagined second board.
- A global survival/death penalty, corner bonus, extra rewards for exceptional final scores, or adding multiple remaining-score estimates.
- Full historical-buffer rescoring, unbounded event retention, longer replay horizons, or more optimizer passes by default.
- Parallel training workers yet. They introduce state coordination, reproducibility, and competing CPU/memory demands while the ranking and replay behavior are changing. First reduce repeated work in the existing worker.

## Performance evidence

The previous audit's saved counters show 1,267,852 moves in the last 1,000 games, taking 17.19 minutes including scheduled evaluation/checkpoint work, or 0.814 ms per played move. The first 1,000 games took 5.94 minutes at 0.676 ms per move. Most of the increase was longer games, not exponential growth in per-move computation.

A new isolated timing probe used the same unmodified 6,000-game checkpoint and 2,000 shuffled positions drawn from the previously reconstructed games 5,970 and 5,981. It measured three paths, warming up the JVM and rotating their order across five measured rounds. Deterministic-fact caches were cleared before each pass; reuse within a pass remained enabled.

| Path | Median microseconds per board | Allocated bytes per board |
| --- | ---: | ---: |
| Existing learned predictions | 60.417 | 172,838 |
| Existing predictions plus compact preview observations | 64.787 | 176,121 |
| Existing predictions plus full evaluation after each first slide | 224.882 | 667,246 |

The compact path's median was about 7% higher; the full nested evaluation path about 3.7 times the baseline, with about 3.9 times the allocation. Individual rounds overlap for the first two paths, so 7% is not a precise overhead forecast. The contrast with full nested evaluation is large.

Limits: this is a microbenchmark on a limited board sample, not a complete training experiment, playing-strength comparison, or exact implementation of the proposed preview module. The compact path calculates representative numerical changes and gap observations; it has no learned preview parameters, gradient work, UI explanations, or complete probability analysis. Allocation means temporary objects created, not retained RAM. End-to-end training slowdown cannot be inferred by applying these ratios directly to the 17.19-minute baseline.

Use 20-25% added end-to-end time per move as an initial engineering budget to investigate, not a measured promise or absolute threshold. If the combined change exceeds that, simplify features and reuse work before adopting it. A slower algorithm may still be preferable if it reaches a given evaluated strength sooner in wall-clock training time. Measure both strength per game and strength per hour.

### Probe artifacts

- `target/next-version-performance/PreviewCostAudit.java`
- `target/next-version-performance/results.txt`
- Separate compiled classes in `target/next-version-performance/classes/`

The diagnostic did not update learned weights or save a checkpoint. The checkpoint SHA256 before and after matched:

`c132c37b06d96b36ba52bec6b00b47494f6e1f64ea7dfcb416e493ad3225f8aa`

## Rollout and validation order

1. Introduce exploration scheduling and event replay as independently selectable experimental changes. Keep the current ranking as the baseline.
2. Add the compact learned preview module and probability observations. Test new contributions, bounded caches, zero-initialized random behavior, explanation sums, and exact save/resume. Treat removal of the terminal override as a separate switch during comparisons.
3. Compare control, replay/exploration changes, preview changes, and the combination using paired evaluation seeds and at least two independent training roots. Screening runs are not enough to establish improved rare large-tile performance; continue promising configurations into the advanced-score region.
4. Evaluate at matched game counts and matched training time. Retain unchanged v7 and evaluate final candidates on a new seed set after choosing settings.

No guarantee that these changes remove all low scores or produce a breakthrough. The strongest evidence supports improving access to rare informative experiences and avoiding repeated full evaluation inside a preview.

## Research context

[Prioritized Experience Replay](https://arxiv.org/html/1511.05952v4) discusses prediction-error priorities, stochastic coverage, importance correction, and sensitivity to noisy outcomes. [Prioritized Sequence Experience Replay](https://arxiv.org/abs/1905.12726) studies directing replay through sequences. These motivate bounded experiments; their results do not establish improvements for this implementation.
