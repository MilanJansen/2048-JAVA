# V14: named board facts + exact-value patterns, learning after every move

V14 is the default for **Start new run** (Interpretable ranking). Resumed models keep their saved learner.

## Why this design

Frozen ablations on the same 200 held-out seeds (scripts in `tools/analysis/TableAblation.java`, results in `docs/analysis/table-ablation/`):

- v8's **named board facts** are its backbone. Switching them off drops v8 from 26,465 to 387 (7,500 games).
- **Exact-value rows, columns and 2x2 blocks** and the largest tile's position add strength later (about 3,500 and 5,000 points at 7,500 games).
- v8's **neighbour rings, tile movement, neighbour changes and relative lines** showed no measurable contribution (about 99,000 of its 132,000 entries).
- v13 relied on neighbour pairs; its relative patterns contributed nothing and its **size coefficients reduced** its score (removing them: 4,388 → 5,267).

Step 1 (`docs/analysis/lean-v8-step1/`): v8 without the four unused table groups, trained fresh for 1,000 games, matched v8 (12,341 vs 13,060, paired −719 ± 997).

Step 2 (`docs/analysis/online-step2/`): the same inputs with the v14 learning rule reached **40,280 ± 2,427** after 1,000 games, at 0.16 ms per move instead of 1.6–1.9 ms.

## What the model looks at

1. Named board facts (v8 `BoardFacts`, 232 facts and 21 combinations).
2. Lean relational tables: exact-value and relative largest-tile position, exact-value rows/columns, 2x2 blocks (v8 families 1, 2, 6, 8).
3. ~~v8's preview of the next slide~~: removed on 10 Dec 2026. Two 1,000-game runs without it scored +1,331 ± 3,502 and +3,032 ± 3,653 versus with it (paired, same 200 seeds; `docs/analysis/v14-no-preview/`), so it was not pulling its weight. V14 runs saved before then keep their preview.

## How it learns

After each real move, the move's value is moved toward *points earned + best value on the next board* (or the points alone when the game ends). No replay buffer, delayed copy or deliberate exploration; tied best moves are chosen randomly. Each value keeps two sums, E (signed errors) and A (absolute errors); its step is |E|/A (Jaśkowski 2016, temporal coherence learning), times 1 / (squared size of the inputs). Settled values change little; values whose errors keep pointing one way still learn quickly.

## Explanations and Workbench

- **Why this move?** lists what each compared move changes on the board (merges, empty cells, largest tile) before the learned contributions. Contributions add up exactly to the move's value.
- **How good is each move?** (Simulation) ranks every direction with its value, the gap to the best and a verdict (about equal < 1%, slightly worse < 5%, otherwise clearly worse), plus a tally for the current game.
- **Why this move?** can group its rows by topic, or by tile, row or column (each group's points are the exact sum of its facts), or show each fact. Click a column header to sort; filter by which move a row favours, a minimum advantage, or a name. Drag the divider to give the table more room.
- **Step back** undoes the last simulated move; stepping forward again replays the same move and the same new tile.
- **Slower / Faster** and **Play to end** control the simulation speed (2 s per move to as fast as possible).
- **What it learned → Overview** ranks learned factors by how much each alone can change a move's estimate, with its most and least favoured values.

## Persistence

Checkpoint format 14 (learner payload 4; payload 3 = early v14 with preview) stores the fact weights, pattern table and every step-size sum, plus RNG state and histories. Earlier builds cannot read format 14.

## Limits

Strength figures are from single training runs on one seed. The long-run ceiling is not yet measured; run it with `train --games N` and evaluate with `evaluate --seed <new seed>`.
