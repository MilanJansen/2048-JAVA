# Version 8 implementation and validation

Implemented on 2026-09-04. This report records the initial checks, not a claim of sustained improvement over thousands of games. The [design proposal](2026-09-04-next-version-proposal.md) explains the choices.

The user subsequently requested individual exploratory moves instead of forced bursts. The current scheduler allows chance pairs and blocks a third consecutive exploratory selection in LIGHT/LATE; initial warmup is unchanged. Storage format 9 preserves this counter and loads existing v8 models without resetting learned values. The strength and timing experiments below used the original burst schedule and have not been repeated for this adjustment.

## What changed

- New runs use v8 with learned lightweight previews, exploration groups and event-focused replay enabled. The hand-coded terminal ceiling is disabled by default. Only actual game score enters reward targets; terminal observations have no future score, with no invented loss penalty.
- For each real first move, the player observes four conditional second slides without an imagined spawn. Forty observations feed 680 jointly trained curve weights, initialized to zero on a fresh run or upgrade. It does not add two complete action values or fixed hypothetical merge rewards. The same combined ranking is used in play, training targets and frozen evaluation.
- Spawn exposure describes the probability of occupying the union of gaps inside planned pairs of tiles worth at least 8. It is not a probability of losing every merge or ending the game. Low tile pairs are excluded from this measure because spawned equal tiles can create alternative merges. Explanations distinguish these conditional observations from the certain first slide.
- After the existing exploratory warmup, episode assignments are 70% no random exploration, 15% light exploration and 15% exploration activated later in the game. Later exploration uses short bursts. Budgets and activation depend on recent game lengths, not knowledge of when the current game will end. Actual exposure is measured; these proportions do not guarantee exactly 1% random moves.
- Event replay retains up to 16 moves leading into actual large score gains or large positive/negative prediction errors. Sampling refreshes error priorities while retaining random coverage. Whole-game score deviation remains diagnostic context, not a blanket reward or punishment for all its moves.
- The new overview reports exploration groups, actual random selections and policy deviations, event retention, replay errors and active milliseconds per observed move. Expensive move explanation text is generated on demand.
- Versioned checkpoints retain new weights, optimizer state, replay metadata, exploration RNG and settings. Normal v7 resume preserves the old algorithm; explicit upgrade creates a separate v8 run and retains existing learned weights.

The new preview cache is capped at 4,096 boards. Recent complete trajectories and event windows together retain at most 131,072 moves. The optimizer still uses a 32-example batch with two sequence slots and a maximum 16-move sequence. This bounds the added mechanisms; it does not make every existing structure constant-sized, since relational pattern tables can still grow as novel patterns appear.

## Regression and compatibility checks

`.\run.ps1 test` passes **78,935 assertions**. Coverage includes rules, zero-initialization equivalence to random play, learned preview contributions summing to predictions, direct score-feedback updates, gap probability checks against independent enumeration, exploration budgets and activation, bounded event retention, exact save/resume, evaluation isolation and desktop rendering.

An untrained model still matches random play score-for-score over 200 fixed evaluation games: both average **1,155.4**.

The actual user's 6,000-game v7 checkpoint was also continued in memory using both the previously compiled v7 implementation and the new compatibility implementation. The following three games matched exactly:

| Game | Score | Moves |
|---|---:|---:|
| 6,001 | 36,268 | 1,883 |
| 6,002 | 14,724 | 872 |
| 6,003 | 16,116 | 954 |

The resulting serialized v7 learner bodies were identical, including optimizer, replay and random-generator state. Their SHA-256 was `73cabfe6c1ee3ed9a513ada2feb2facd7b55a10df518a5b4540f460b12c7d056`. The new container's explicit compatibility footer was excluded from that comparison.

## Short continuation screening

All modes started from the same original 6,000-game model. Each trained 60 additional games with training root `2026090417`. Frozen evaluation used 80 common seeds derived from `2026090401`, separate from training. The ceiling-on mode is a diagnostic control, not the default.

| Mode | Initial frozen mean | Frozen mean after 60 games | Training moves | Active ms / move | Frozen games below 5,000 |
|---|---:|---:|---:|---:|---:|
| v7 control | 26,801.4 | 25,873.0 | 75,664 | 1.056 | 1 / 80 |
| v8 default | 26,799.4 | 27,434.7 | 83,212 | 0.935 | 0 / 80 |
| v8 with terminal ceiling | 26,801.4 | 29,299.4 | 79,949 | 0.930 | 0 / 80 |

Both v8 training continuations reached a 4,096 tile twice; the v7 training continuation did not. These counts concern the 60 training games, not the frozen evaluation.

The default v8 result is encouraging, but 60 training games and 80 evaluations do not establish a durable improvement. The higher ceiling-on result also prevents claiming that removing the ceiling improved strength. Its default removal follows the requirement that action preferences be learned from score. Individual evaluation results were not retained by this probe, so this report does not attach a significance claim to these mean differences.

Timing includes recorded active evaluation and saving overhead. Modes ran sequentially in one JVM and encountered different boards and game lengths. The result supports comparable cost in this screening, not a universal speedup.

Artifacts: `target/v8-validation/continuation-01/results.csv` and separate mode folders. Reproduction driver: `src/test/java/learning/PreviewExperiment.java`.

## Independent fresh starts

Two training roots were each tested with v7 and v8 for 200 games from zero. Execution order was reversed for the second root. Each frozen model was evaluated over 100 common seeds derived from `2026090488`; random play averaged **1,144.4** on those seeds.

| Training root | Mode | Training moves | Active ms / move | Frozen mean | Approximate 95% mean margin |
|---|---|---:|---:|---:|---:|
| 202609041 | v7 | 27,668 | 0.798 | 6,672.1 | ±591.7 |
| 202609041 | v8 | 28,666 | 0.554 | 6,969.8 | ±571.4 |
| 202609042 | v8 | 28,408 | 0.537 | 6,731.5 | ±579.5 |
| 202609042 | v7 | 27,722 | 0.527 | 8,017.1 | ±680.4 |

These are per-model mean uncertainty estimates, not confidence intervals for a paired difference, and do not capture variability from repeated training. The results are mixed: v8 scored higher with one training root and lower with the other. Both fresh v8 models learned substantially beyond random play. At about 28,000 training moves these runs were still in warmup; they do not measure mature exploration groups or rare late-game learning. The continuation experiment and dedicated scheduler checks cover those mechanisms separately.

The first v7 timing includes greater JVM warmup effects. The later v7/v8 timings again show comparable cost, without proving equal performance across all run sizes.

Artifacts: `target/v8-validation/fresh-01/results.csv`. Reproduction driver: `src/test/java/learning/FreshPreviewExperiment.java`.

## Model preservation and next measurement

The source model `runs/experiment-20260903-225255-v7_new/latest.model` remains unchanged. Its SHA-256 is `c132c37b06d96b36ba52bec6b00b47494f6e1f64ea7dfcb416e493ad3225f8aa`. All experimental checkpoints are under `target/v8-validation`, separate from user runs.

The useful next evidence is a longer v8 continuation with repeated frozen evaluations, tracking the score distribution and lower tail as well as its mean. The initial tests do not demonstrate a solved corner strategy, calibrated absolute action values, elimination of low scores, or consistent superiority over v7.

New desktop runs use the defaults above. **Upgrade to v8 & continue...** forks an existing v6/v7 model into a new folder. Normal **Resume latest...** retains that model's saved algorithm. For controlled comparisons, the CLI accepts `--preview`, `--events`, `--exploration-groups` and `--terminal-bound` with `on|off` when creating or upgrading a run; settings persist on resume.
