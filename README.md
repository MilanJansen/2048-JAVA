# 2048 Learning Lab

For the current project state, saved-model comparisons, user decisions and unresolved issues, read [HANDOVER.md](HANDOVER.md) (updated 8 December 2026).

A Java desktop prototype that learns to play 2048 from **official game score alone**. Train without a game window, save the learned model, resume later, and watch a frozen checkpoint explain its decisions.

New runs use **version 14**. It adds up two kinds of learned values for each legal move: v8's named board facts (empty cells, available directions, next-slide merges and points, the chance each direction stays open after the new tile, tile value per cell, rising/falling rows), and exact-value patterns for every row, column and 2x2 block (v8's preview was dropped on 10 Dec 2026; it made no measurable difference). After **every** move it nudges that move's value toward the points it earned plus the best value on the next board (zero at game over). Each value has its own step size that shrinks once its corrections cancel out (temporal coherence). There is no replay, delayed copy or deliberate exploration. All values start at zero (random play) and the official score is the only reward. On the same 200 held-out seeds, v14 after 1,000 games averaged about 40,000 points, against 26,465 for the v8 7,500-game model, at roughly a tenth of the time per move. See [the v14 analysis and design](docs/V14-ONLINE-LEARNER.md). Resuming an older model keeps its saved learner; earlier versions, including v13, remain loadable.

Previously (v13): New runs use **version 13 relative relationship ranking**. Each relationship shares a learned base contribution and a learned coefficient multiplying its actual tile size; there are no separate relationship tables per tile value. Neighbour pairs are counted once, and combination adjustments have explicit reference arrangements. The two-slide preview adds only a learned fraction of the second board's difference. Exact one-spawn checks exclude impossible continuations and distinguish slide failure from disruption of planned merges. Exploration and event replay are retained. It is implemented in Java without an ML framework. Choose **Start new run** and an empty folder for v13; resuming an older model retains its saved learner. See [the v13 design and regression checks](docs/V13-SIZED-RELATIONSHIPS.md). The neural learner remains an optional baseline.

Trained version-8 models can be copied into the optional **version 11 direct-event revision**. It uses one existing replay slot for the retained event move and the other for its preparation, and it stops preparation sequences before recorded exploratory decisions. It does not use complete-game return targets, new rewards, a terminal penalty, or extra training batches. Controlled continuation substantially reduced ending-value inflation without a measurable slowdown. In a later 2,000-game paired continuation, v11 improved significantly from its own starting policy and caught up to v8, but did not establish stronger final play. The desktop labels this action experimental and always creates a separate sibling run folder.

**The move-value model is learned from score.** Every learned contribution starts at zero, and tied highest estimates choose uniformly among legal moves. A fresh interpretable model therefore plays exactly like the random baseline when given the same game and action seeds. Immediate points and conditional next-move opportunities have learned valuations, with no automatic merge bonus or risk penalty. Version 8 removes version 7's programmed terminal ceiling by default. Actual score increases remain the training feedback.

The game continues beyond 2048 until no moves remain. There are no strategic bonuses for corners, empty spaces, survival, or particular directions. The original game and unfinished ranking experiments remain available in Git history.

**New runs consolidate evidence after each game.** Each real move supplies its earned points and resulting board. Most learning examples mix recent and lifetime experience. Two samples per 32-example batch revisit events: one can train directly on the event move and one uses its preparation sequence. V12 uses no complete-game return targets. Frequently updated parameters change more slowly, with a nonzero rate floor. The complete move estimate supplies one error for board, transition and trust updates. Updates are normalized and jointly bounded.

**Exploration has separate credit assignment.** LIGHT, LATE and warmup games never supply whole-game return targets. Their moves still provide real one-step evidence, and preparation sequences stop before a recorded random decision. A random move can itself be learned from, including how normal play continues afterward until the next random decision. Shared facts can generalize between moves; this isolates the source of a target, not every effect of a parameter update.

**Score accuracy is measured separately from playing strength.** In **Exploration & replay**, the last 100 completed NONE games show predicted versus actual points at the opening and final move, plus average remaining-score bias and absolute error. Positive bias means overestimating. Predictions are recorded during play before that game's updates; the summaries weight games equally. The corresponding rows are exported as `score-accuracy.csv`. These are noisy observations of the policies that actually played those games, not promises about future outcomes.

**Version 6 adds the tile context missing from the earlier replacement.** The model sees each tile's value relative to the largest, its borders before and after moving, and counts of neighbours at every signed stage difference before and after the move. Shared tables also learn local neighbour patterns, complete four-cell line patterns, and two-by-two patterns. Rotations and reflections share these new relationship entries; the existing position-specific curves remain independent. Nothing assigns a reward for staying in a corner or keeping a neighbour. See [the vocabulary](docs/VOCABULARY.md) for the exact representation and [validation](docs/VALIDATION.md) for its measured limitations.

![Learning dashboard before the first training game](docs/screenshots/training.png)

## Start the app

Requires **JDK 17 or newer**. No external runtime libraries, ML services, accounts, or GPU are needed.

On Windows, from the project folder:

```powershell
.\run.ps1
```

The launcher finds `JAVA_HOME`, `javac` on PATH, or the JDK bundled with IntelliJ. It compiles and packages the app locally, including a packaging fallback for IntelliJ runtimes that omit `jar.exe`.

On macOS/Linux, with a JDK on PATH or `JAVA_HOME` configured:

```sh
sh run.sh
```

With Maven, `mvn package` runs the regression suite and creates `target/2048-lab.jar`. Maven may download its build plugins on first use; the launch scripts require no downloads. You can then run `java -jar target/2048-lab.jar`.

In IntelliJ, reload the Maven project, select an installed JDK 17+ as Project SDK, and run `game.Main`. The project no longer targets Java 8.

## Desktop workflow

**What it learned → Learned factors** shows saved coefficients directly. For v13, relative position has separate **base** and **size coefficient** views; contribution = base + size coefficient × tile / 256. Detailed pattern tables show the same two components, and explicit combination adjustments. The simulation's explanation calculates the actual contributions on its board. Preview trust is in **percent**, with slide-failure and original-pair-disruption contexts. These are model contributions under stated reference conventions, not uniquely determined causal strategy benefits or measured extra game score. Update exposure includes repeated replay, not independent games or confidence. Summary views reuse entries from detailed tables. V12 retains its earlier factor views.

The overview refreshes when a checkpoint is opened or training finishes and retains a detached snapshot while learning continues. The previous diagnostic boards are under **Example boards**, and **How learning works** explains the process. **Save readable overview...** exports a compact Markdown report to a new file. The same read-only export is available with `./run.ps1 rankings --model runs/demo/latest.model --output learned-rankings.md`.

See [the user's v11 model at 11,582 games](docs/analysis/v11-learned-rankings-11582.md) for concrete learned preferences.

1. In **Learning & results**, enter a game count, select **Interpretable ranking** or **Neural baseline**, choose an empty run folder, and click **Start new run**. **Random each run** is enabled by default: every new run chooses a fresh starting seed, displayed in **Run seed** and saved in the checkpoint. Uncheck it to enter a particular seed and reproduce a run. Training runs on a background worker with no game window or animation delays.
2. Watch the rolling average training score, frozen-model evaluation, random baseline, score/tile distributions, and recent games. Each green point averages the most recent 100 training games at that point in the run; before game 100, it averages all games completed so far. The graph spans the whole run. Evaluation uses 32 fixed validation seeds every 100 games by default.
3. **Stop & save** finishes the current game and saves. Closing the window during training does the same. To continue later, set the number of *additional* games and choose **Resume latest...**.
4. **What it learned** shows predictions and grouped reasons on four fixed diagnostic boards at each evaluation milestone. Select a board, milestone, and alternative move. Tied estimates are identified explicitly. Plot move advantages over that alternative, or switch to remaining-score estimates. Those boards never supply training examples or rewards. The graph shows changing predictions; use the score evaluation graph to assess playing strength.
5. **Open results...** loads the history of any checkpoint. Scores and explanation milestones are also exported to CSV.
6. In **Simulation**, select a checkpoint and click **Watch selected**. Use **Play**, **Pause**, **Step**, the move-delay slider, and a reproducible game seed. The loaded agent uses frozen estimates, choosing randomly among tied best moves. Pausing or inspecting an explanation preserves the displayed next move. **Random baseline** plays uniformly random legal moves for comparison.
7. **Why this move?** explains the upcoming decision on the visible board. Compare any two legal directions, inspect supporting and opposing contributions, and preview both slide results before the random tile appears. Hide **Boards after each move**, or drag the divider, to give the reason table more room. Group rows by topic or by tile, row or column, sort by any column, and filter by advantage or name. Select a row to read its complete observations, including a tile's original and resulting positions and its changing neighbours. Include unchanged facts for the full vocabulary. The total accounts for the full difference between the two predictions.
8. Use **Resume latest...** with a run's `latest.model` to keep training that run. Detailed game reviews remain enabled when they were enabled in the saved run.

The four displayed action values are the model's estimates of remaining score. They can be inaccurate, especially early in training. Loading earlier checkpoints and restarting with the same seed lets you compare behaviour. `best.model` is selected from repeated evaluations on 32 fixed validation seeds; after many checkpoints it can overfit that small set. For an important comparison, evaluate plausible checkpoints on a separate seed set instead of assuming `best.model` is strongest.

**Game reviews** shows each recorded game's score relative to the preceding 100 games and examples from both ends of the outcome-error range. Select a move to see its board, the prediction recorded during play, actual remaining points, and estimates immediately before and after the mixed replay updates at that game boundary. The lifetime score is context for investigation; it is not assigned to every move as a reward. Up to six examples per game are kept in the overview, while every transition enters the learner's recent and lifetime sampling process. Other sampled games can move shared board facts too, so a row is statistical evidence rather than a causal verdict.

**Save completed-game review details** controls the historical rows and CSV exports. Stable learning still consumes completed trajectories when those details are disabled. **Fork and record reviews...** creates a new sibling folder when inspecting an older checkpoint, preserving the original run and its learning method.

**Version 8** adds a lightweight preview of each possible next slide, retaining changes across both moves and explicitly conditional opportunities. It calculates the probability that a spawn occupies gaps inside planned pairs of tiles worth at least 8. It does not enumerate a future game tree or treat imagined moves as experience. Forty numerical observations feed a jointly learned adjustment, starting at zero. Simulation explanations and **What it learned** include a **Conditional next-move preview** group.

After warmup, exploration is assigned per game: 70% without exploration, 15% with light exploration, and 15% with exploration starting later. LIGHT and LATE make individual random choices: a second consecutive random move can happen by chance, but a third is blocked so the learned policy gets the next move. There are no scheduled bursts or mandatory gaps after a single random choice. Budgets are based on recent game lengths; unused random moves are not forced. This targets roughly the previous 1% overall exposure, rather than guaranteeing exactly 1%. The initial decreasing warmup remains unchanged. **Exploration & replay** shows group averages, actual selections, changed choices, replay statistics, target errors, and active time per move. All training groups learn; frozen evaluation does not.

Event replay keeps up to 65,536 recent trajectory moves and a bounded lifetime collection of windows of at most 16 moves. Separate reservoirs preserve different score scales and positive/negative prediction errors. Sampling mixes 75% event windows and 25% recent starts once events are available. Version 9 splits stored sequences before exploratory moves and samples both event moves and preparation. Within each event bucket, stochastic priority and importance correction are used; bucket retention and sampling deliberately emphasize rare events. Priorities are refreshed when sampled. Final-score deviation is overview context, not a reward assigned to every move. These changes run even when detailed game-review records are disabled.

**Experimental version 11** applies only the direct-event and exploration-boundary parts of that design to a trained v8 model. It deliberately leaves complete-game return learning disabled. One of the two existing event slots selects the recorded event itself; the other can select a move leading into it. This changes which saved evidence is revisited without changing the learned weights at the fork boundary. [The controlled comparison](docs/analysis/2026-09-04-v11-controlled-comparison.md) records the measured calibration improvement and inconclusive score result.

**Legacy version 7** instead prioritizes whole games by deviation from the preceding 100-game average and samples arbitrary sequence starts. It retains its original behavior when resumed.

In legacy version 7, guaranteed final moves are capped by their immediate score, shown as **Known end-of-game bound**. This override is off in version 8 by default; observed terminal transitions still have no continuation points. Removing the override can change an upgraded model's playing strength immediately. New preview contributions need training before they can help.

The **Legacy upgrade to v8...** button retains the earlier v6/v7 upgrade workflow. **Experimental v11 event replay...** accepts a v8 checkpoint and creates a separate fork with the event revision; the source checkpoint remains unchanged. For version 13, choose **Start new run** and an empty folder. All values and preview trust start at zero; no earlier model knowledge is imported. V13 is not an upgrade of old coefficients.

The run seed initializes a sequence of different game seeds; it does not replay the same game throughout training. Resuming continues that sequence and the existing learned state. Training games update the model and include exploratory moves. Evaluation uses frozen preferences on a separate, repeatable set of game seeds, without learning or exploration except for random tie-breaking. Evaluation games do not count toward the requested training total. Simulation retains its manually chosen game seed.

![Simulation with exact move contributions and outcome previews](docs/screenshots/playback.png)

![Learning overview on fixed example boards](docs/screenshots/insights.png)

These screenshots show an untrained model: all estimates and learned contributions are zero. Its before-learning evaluation equals the random baseline. Simulation can play games without changing those weights.

## Headless training and evaluation

```powershell
# A fresh run of 1,000 games with an automatically chosen seed
.\run.ps1 train --games 1000 --output runs/demo

# Choose a particular starting seed when reproducibility is wanted
.\run.ps1 train --games 1000 --output runs/reproducible --seed 42

# Close the process, then continue with another 1,000 games
.\run.ps1 train --games 1000 --resume runs/demo/latest.model

# Upgrade a v6/v7 model without training yet, preserving its existing knowledge
.\run.ps1 upgrade --model runs/v7/latest.model --output runs/v8
.\run.ps1 train --games 1000 --resume runs/v8/latest.model

# Experimentally fork a trained v8 model with direct event replay, then continue it
.\run.ps1 upgrade-events --model runs/v8/latest.model --output runs/v11
.\run.ps1 train --games 1000 --resume runs/v11/latest.model

# Independent experimental switches (new runs and upgrades only; resume restores them)
.\run.ps1 train --games 1000 --output runs/without-preview --preview off
# Also available: --events on|off, --exploration-groups on|off, --terminal-bound on|off
# Defaults are on, on, on, off respectively, including --preview.

# Watch the checkpoint selected by validation score
.\run.ps1 play --model runs/demo/best.model

# Evaluate on a NEW seed set, without training; also reports the random baseline
.\run.ps1 evaluate --model runs/demo/best.model --games 500 --seed 9876

# Print the saved evaluation history
.\run.ps1 report --model runs/demo/latest.model

# Inspect a decision without a window (16 cells, row by row; 0 means empty)
.\run.ps1 explain --model runs/demo/best.model --board "2,2,2,4,0,4,0,0,0,0,8,0,0,0,0,0" --move right --compare left

# Run the original neural baseline in its own folder
.\run.ps1 train --games 1000 --output runs/neural --learner neural

# Fork an earlier checkpoint into a new run folder
.\run.ps1 train --games 1000 --resume runs/demo/checkpoints/game-0001000.model --output runs/fork

# Record completed-game review details in a separate fork
.\run.ps1 train --games 1000 --resume runs/demo/latest.model --review on --output runs/with-reviews

# Train without retaining the detailed Game reviews history
.\run.ps1 train --games 1000 --output runs/no-reviews --seed 42 --review off

# Inspect a saved after-game review (omit --game for the most recent one)
.\run.ps1 reviews --model runs/with-reviews/latest.model --game 1100
```

The same arguments work with `sh run.sh` or `java -jar target/2048-lab.jar`. Use `--help` for all commands. New runs accept `--learner`, `--eval-every` and `--eval-games`; resumed runs restore the learner type, settings and seed. Neural weights cannot be converted into meaningful named contributions; start a new interpretable run for those explanations.

For new training runs, omitting `--seed` or supplying `--seed random` chooses a fresh seed. The actual number is printed before training and saved with the run. `--seed NUMBER` remains reproducible. Evaluation and simulation seeds retain their separate behaviour.

New runs default to `--review on`; the flag controls saved review details, not learning. Resuming restores the setting; changing it requires a new `--output` folder. V13 checkpoints use format 13 and save base/size coefficients, bounded trust, exposures, delayed estimator, replay, RNGs and histories. V12 (including its contextual experiment) remains format 12; earlier learners retain format-11 payloads and original behaviour. V11–v13 do not use complete-game return targets. Earlier application builds cannot read v13 files. New v13 training starts fresh.

Interpretable checkpoints from the earlier fixed immediate-score policy are incompatible with this fully learned policy. Start a new run in an empty folder; old files are preserved. No old weights or experiences are imported. Neural checkpoints from versions 1 and 2 remain supported. For a reproducible tied choice in `explain`, supply `--seed`; its default is 0.

Training and frozen evaluation use the established sequential path. Each completed training game changes the model used by the next game. Ctrl+C requests a save at the next episode boundary. Force-killing the process can lose games since the last checkpoint. New runs refuse nonempty output folders, and a lock prevents two trainers from writing the same run.

## What gets saved

| File | Contents |
| --- | --- |
| `latest.model` | Full resumable state: learner type and method, weights, activation counts, relational tables when present, delayed estimator, recent and lifetime replay, RNGs, settings, and histories |
| `best.model` | Available checkpoint with the highest mean validation score in this run folder |
| `checkpoints/game-XXXXXXX.model` | Historical checkpoints, including the initial model |
| `score-accuracy.csv` | Up to 100 recent NONE games: estimates recorded during play versus actual remaining points, opening score and final-move points |
| `games.csv` | Every completed training game's score, highest tile, move count, seed, session, exploration, and loss |
| `evaluations.csv` | Evaluation means, approximate 95% mean intervals, baseline, and highest evaluation score |
| `evaluation-scores.csv` | Individual model and random baseline evaluation scores |
| `learning-insights.csv` | Milestone, fixed board, legal action, highest-estimate and selected-for-comparison flags, estimate, and each reason group's contribution |
| `summary.txt` | Run settings, progress, and latest evaluation |
| `game-reviews.csv` | Every reviewed game's prior average/spread, score deviation, priority, exploration count, review updates, extra replay, and mean prediction changes |
| `review-moves.csv` | Up to six saved examples per game, with board, played move, actual remaining score, predictions, and measured review changes |

Checkpoint writes use atomic replacement where supported. The checkpoint is authoritative; CSV exports are regenerated on save. Run folders and build artifacts are ignored by Git. Keep a copy of a run folder if you want to move it to another machine.

Version-5 and version-6 interpretable checkpoints retain 32,768 recent transitions plus a uniform reservoir of up to 131,072 transitions sampled from the lifetime of the run. This bounds replay memory while representing old and new play. Version-6 relationship tables grow as new patterns are encountered, up to four million entries per estimator; existing entries remain trainable at that limit. Recorded review summaries/examples persist separately. Older checkpoints retain their original replay representation. Evaluation and simulation never add entries or update weights.

Version 7 retains those limits and stores up to 128 completed trajectories, capped at 131,072 moves in total. Delayed-table synchronization copies changed entries since the last snapshot and reuses existing entries. A full synchronization is used after loading or changing sources. Sequence work per batch is capped, so it does not grow with the total number of games played. Longer games still require more time, and saved diagnostic history grows with the run.

## Verification

The retired version-4 completed-game updater initially improved a short continuation experiment, but the user's later 8,888-game run revealed repeated large policy collapses. The version-5 validation and the historical measurements are recorded in [VALIDATION.md](docs/VALIDATION.md).

![A completed-game review from the extension comparison](docs/screenshots/reviews.png)

```powershell
.\run.ps1 test
```

Or `sh run.sh test` / `mvn test`. The dependency-free regression suite checks game rules, move traces, exact spawn probabilities, vocabulary ranges, stable averaging after a disappointing outcome, actual learning in both models, explanation sums, evaluation/explanation isolation, checkpoint corruption, legacy compatibility, concurrent writers, and exact continued learning after save/reload. It exercises desktop Stop & Save, verifies that inspection does not reroll a pending move, and renders learning, simulation and explanation-overview screens to `target/test-results`.

The suite compares a fresh interpretable model with random play over 200 evaluation games and requires every score to match exactly. It also checks learned preferences, automatic run seeds, reproducible continuation, neutral relational features, geometric sharing, and exact explanations. Two version-6 training roots averaged about 13,900 points over 200 separate evaluation games after 1,000 training games; one reached 15,344 after 2,000. Corner retention improved in the longer run, but neighbour retention and absolute score calibration remain incomplete. See [VALIDATION.md](docs/VALIDATION.md) for current and historical measurements and their limits.

Short training runs can fluctuate; the graphs report actual results. Contributions explain the learned calculation, not proven causal rules. Correlated properties can share credit and have counterintuitive individual signs. Parallel workers remain a future extension. See [the design notes](docs/DESIGN.md) and [the vocabulary](docs/VOCABULARY.md) for definitions, learning settings and limitations.
