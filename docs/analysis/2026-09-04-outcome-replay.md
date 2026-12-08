# Version 7: terminal bounds, outcome replay and incremental snapshots

Implemented on 2026-09-04. Official game score remains the only reward. The relational representation and learned parameters are retained.

## Changes

- Delayed relational tables reuse their entries and synchronize only keys updated since the previous snapshot. Full copies remain available after loading, changing sources, editing the destination or another snapshot consuming the journal. Feature activation norms are cached. These changes preserve legacy numerical behavior.
- A move for which **every** possible next tile ends the game has its predicted remaining score bounded to `[0, points earned by this move]`. No random future tile is inspected. A partly terminal distribution retains its learned estimate. The correction is explicitly displayed as **Known end-of-game bound**, including its exact contribution to the selected move's estimate. Zero initialization remains zero, including final merges.
- Two examples per full 32-example batch now use completed-game sequences of at most 16 moves, with lambda 0.9 and a trace cut when recorded play disagrees with the current greedy policy. The remaining 30 examples retain mixed recent/lifetime one-step learning. There are no additional optimizer passes or whole-game positive/negative rewards.
- Both low and high score outliers receive more frequent sequence sampling. Priority compares final score with up to 100 preceding games; importance weights compensate for the priority bias relative to uniform episodes. This prevents simply amplifying every update from an unusual game. The existing activation-based rates and whole-batch update limit remain.
- At most 128 complete trajectories and 131,072 trajectory moves are retained. The existing 32,768 recent transitions and 131,072 lifetime transitions remain. Sequence work per batch is bounded independently of total games trained.
- New/upgraded models reduce random exploration from 100% to a floor of 1% after 99,000 observed moves. Legacy models retain their original exploration schedule unless explicitly upgraded.
- The Game reviews footer, CLI report and summary export show actual sequence-sampling counts, including unusually low/high games. Detailed review recording is optional; outcome learning remains active when those records are disabled.

## Existing knowledge and compatibility

The original source was `runs/experiment-20260903-225255/checkpoints/game-0006000.model`:

```text
SHA256 80b8d1bf14ff4a19ed3de3cbc0b76d6220a1fd20a5422753d245028752ad9eb4
6,000 games; 4,561,303 observed moves; 103,354 relational entries
Training root seed 6867617430723642039
```

Its hash was unchanged after the work. The prepared user run is `runs/experiment-20260903-225255-v7/latest.model`. It retains the original 6,000-game weights, optimizer, both replay stores and training RNGs. No experimental continuation weights were inserted into this run. Its outcome baseline uses prior scores; its trajectory replay starts collecting with the next game. The terminal bound applies immediately. The frozen evaluation at the upgrade boundary is remeasured; earlier history is retained, and best-model selection starts from the upgraded policy. `upgrade.txt` records the boundary.

The desktop action **Upgrade v6 & continue...** and CLI `upgrade --model SOURCE --output NEW_FOLDER` expose this operation. The CLI upgrade saves without training; the desktop action then runs the requested number of additional games. Ordinary Resume retains a model's saved learning method. New runs use v7. Checkpoint format 7 persists outcome trajectories, priorities, counters and prior-score statistics. Older supported modes retain their original update rules when saved in the new container.

## Verification

`run.ps1 test` passed **69,795 assertions**. New contracts cover:

- Guaranteed final merges, guaranteed zero-point endings, and uncertain spawn outcomes.
- No initial immediate-score preference; all 200 fresh-model evaluation scores still equal random play exactly (mean 1,155.4).
- Explanations account for the rule-derived bound.
- Delayed score propagation and cutting off a non-greedy recorded continuation.
- Extra sampling of both score tails, importance correction, bounded trajectory memory, and exact outcome replay serialization.
- Exact v6 loading/continuation, preserved upgrade weights, source-file preservation and refusing populated destinations.
- Independent target entries, retained object identities, new entries, changed sources, multiple destinations, edited destinations and downstream snapshot invalidation.
- Existing save/resume, evaluation isolation, UI stop/save, history, and compatibility checks. Most of the overall assertion count remains vocabulary/rules coverage, not independent learning experiments.

The desktop was rendered and inspected at normal and smaller sizes, including the upgrade button and outcome counters. No new ML library was added.

## Copy benchmark

The optional `learning.CopyBenchmark` ran against the archived pre-change v6 jar and the new code, loading the same 103,354-entry checkpoint. Medians of five rounds of 200 repetitions followed warmup; heap limit 768 MB.

| Operation | Original | Incremental |
| --- | ---: | ---: |
| Copy without intervening updates | 1.1057 ms | 0.0002 ms |
| Update 5,000 entries and copy | 1.1153 ms | 0.0944 ms |
| Allocation per update-and-copy cycle | 6,709,904 bytes | 0 bytes measured after warmup |

The partial-update microbenchmark was about 11.8 times faster. This is **not** an 11.8-fold training speedup. First copies still allocate, the journal has retained memory, and model evaluation/feature extraction still dominate much of training. An initial entry-reuse-only implementation removed allocation but increased scan time; the final implementation avoids those full scans between ordinary snapshots.

## Controlled continuation

Both branches start from the same 6,000-game source and continue for 200 training games using the restored game-seed sequence. The control preserves v6 learning and 5% exploration; the new branch combines outcome replay, terminal bounds and 1% exploration. Each is evaluated on 200 common frozen games with root seed `20260917`, separate from the 32-game model-selection set. This comparison tests the combined change and cannot isolate the contributions of its three learning changes.

| Frozen result | Mean score | Approximate 95% margin | Games below 5,000 |
| --- | ---: | ---: | ---: |
| Original checkpoint | 19,295.94 | 1,108.39 | 0 / 200 |
| Upgraded checkpoint, before further learning | 19,377.78 | 1,103.83 | 0 / 200 |
| v6 after 200 additional training games | 19,657.18 | 1,028.97 | 1 / 200 |
| v7 after 200 additional training games | 19,884.82 | 1,123.79 | 1 / 200 |

The paired v7-minus-v6 difference is **+227.64 ± 1,440.97** points. This does not establish a playing-strength improvement. Neither branch showed a large endpoint collapse in this short comparison; it does not establish long-run stability.

The v7 branch sampled 52,530 sequences, including 5,702 from unusually low games and 19,765 from unusually high games (at least one prior standard deviation away, as represented by priority >= 2). These are repeated learning samples, not that many distinct games. Training mean was 18,846.96 in v7 versus 16,286.46 in v6, but training scores include different exploration rates and therefore cannot establish better frozen play. Below-5,000 training counts were 2/200 and 1/200 respectively.

| Recorded continuation time | v6 control | v7 |
| --- | ---: | ---: |
| Moves | 185,105 | 209,460 |
| Seconds, including scheduled evaluation/saving | 137.985 | 194.687 |
| Milliseconds per move | 0.745442 | 0.929471 |

The new branch used approximately 25% more recorded time per move and played longer games. The additional reviews have a real cost despite faster table synchronization. These are local wall-clock observations, not an isolated throughput benchmark; some regression/build work overlapped the control. The v6 control used the intermediate entry-reuse copier, whose numerical behavior is unchanged. Sequence cost and stored trajectories are capped rather than scaling with all historical games. The relationship tables and diagnostic history still grow within their existing policies.

## Remaining limitations

In the 200-game audit of the v7 continuation, 29 selected moves were guaranteed terminal. Their mean estimate was **5.517** points versus an exact remaining reward of **5.655**. None requires an inflated continuation estimate; the ceiling may leave an undertrained prediction below the exact final reward. The original 6,000-game audit had estimated **10,455.956** points for its 40 selected guaranteed-terminal moves, whose actual remaining reward averaged **6.100**. The sampled ending positions differ because the policy changed.

Broader calibration is unresolved: the new continuation's opening estimates averaged **64,612.951**, substantially above its actual 19,884.82 mean score. Moves that can survive some spawns may still have high estimates even when a particular sampled spawn ends the game. This patch cannot treat a random realized death as a certain prior outcome. It also does not establish a learned corner strategy: the audit's corner/neighbor retention measurements remain broadly similar to the original run.

The correct next assessment is a longer continuation with repeated frozen evaluations and additional training seeds, retaining these controls. A single short run is not evidence of a breakthrough or a guarantee of monotonic improvement.

Raw comparison checkpoints, score lists, timings, benchmark outputs and audit are under `target/outcome-v7-validation/`. They are separate from the user's prepared run.
