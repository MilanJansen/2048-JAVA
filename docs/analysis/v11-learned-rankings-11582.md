# What this model ranks

Model: C:\Users\janse\Documents\Prive\Git_repos\2048-JAVA\runs\ab-v11-9582-plus2000\latest.model

Snapshot after 11582 games.

interpretable learner with direct event replay (v11; no complete-game return targets)

The player scores every legal move by adding learned contributions for the resulting tiles, movement, neighbours and conditional next-move preview. It chooses a highest estimate; training can also explore. The only reward is the official score earned. Replay revisits real moves and selected sequences. A correction can change several shared factors, so a single factor is only part of a move's ranking.

Model points express a learned preference. Positive differences favour the selected value over the reference within this factor. They do not measure extra points earned in real games. Other factors also contribute, and current score estimates can be inflated.

Update exposure includes repeated replay and fractional updates. It is not a count of independent games or confidence in a strategy. For combined factors, the smallest component exposure is shown. Zero exposure means no recorded update support; it does not establish that the value is neutral.

## Readable comparisons

These compare exact stored contributions, holding the stated context fixed. They do not compare complete boards.

| Factor and context | Selected value | Reference | Difference in model points | Minimum recorded exposure across compared values |
| --- | --- | --- | ---: | ---: |
| Largest tile: corner, edge or interior — Largest tile: 256 | Corner | Edge | +287.0 | 168,832.0 |
| Largest tile: corner, edge or interior — Largest tile: 512 | Corner | Edge | +618.4 | 205,509.5 |
| Largest tile: corner, edge or interior — Largest tile: 1024 | Corner | Edge | +737.5 | 215,924.3 |
| Largest tile: corner, edge or interior — Largest tile: 2048 | Corner | Edge | +1,366.1 | 142,403.5 |
| Largest tile: corner, edge or interior — Largest tile: 4096 | Corner | Edge | +460.9 | 5,871.6 |
| Largest tile: stay in a corner or move away — All values | Move 1 cell to an edge | Stay in this corner | +157.6 | 23,304.6 |
| Largest tile: stay in a corner or move away — All values | Move 2 cells to an edge | Stay in this corner | +68.4 | 13,132.5 |
| Largest tile: stay in a corner or move away — All values | Move 3 cells to another corner | Stay in this corner | +396.6 | 5,605.9 |
| Largest tile: keep or lose a close-value neighbour — Destination is a corner; no merge | Lose that neighbour | Keep one neighbour one stage smaller | -746.3 | 3,061.0 |
| Largest tile: keep or lose a close-value neighbour — Destination is an edge; no merge | Lose that neighbour | Keep one neighbour one stage smaller | -265.0 | 2,201.5 |
| Empty cells — All values | 2 | 1 | +5,899.4 | 22,011.9 |
| Empty cells — All values | 4 | 2 | +3,207.1 | 56,648.6 |
| Empty cells — All values | 8 | 4 | -2,845.9 | 157,425.6 |
| Available directions before spawn — All values | 2 | 1 | -1,532.7 | 4,038.2 |
| Available directions before spawn — All values | 3 | 2 | +769.5 | 262,832.9 |
| Chance of game over after spawn — All values | 50.0% | 0.0% | -3,671.7 | 0.0 |
| Chance of game over after spawn — All values | 100.0% | 0.0% | -8,538.1 | 537.4 |

## How to read the corner comparison

The corner row adds two position terms: how the model values the largest tile's location, and how it values that specific tile size's location. Cell-specific values, neighbours, movement, line patterns and preview terms also enter a move's total. A positive corner row therefore does not mean the player will always keep its largest tile there. Zero update exposure is a missing-support flag, not evidence that a strategy is neutral.

## Factor catalogue

Every named curve and relationship family is listed below. In the app, select a factor and context to inspect its values and choose a reference. Detailed relationship tables include all stored entries; no top-pattern filter is applied. Preview tables show stored interpolation points.

| Factor | Group | Contexts | Stored/displayed values across contexts |
| --- | --- | ---: | ---: |
| Largest tile: corner, edge or interior | Tile positions | 62 | 186 |
| Largest tile: stay in a corner or move away | Tile movement | 1 | 4 |
| Largest tile: keep or lose a close-value neighbour | Neighbour values | 2 | 4 |
| Relative tile size and position — all stored entries | Detailed relationship tables | 1 | 36 |
| Absolute tile size and position — all stored entries | Detailed relationship tables | 1 | 36 |
| Local neighbour layouts — all stored entries | Detailed relationship tables | 1 | 55829 |
| Tile movements — all stored entries | Detailed relationship tables | 1 | 360 |
| Neighbour changes — all stored entries | Detailed relationship tables | 1 | 21195 |
| Four-cell tile sequences — all stored entries | Detailed relationship tables | 1 | 24387 |
| Four-cell relative-value sequences — all stored entries | Detailed relationship tables | 1 | 25997 |
| Two-by-two tile patterns — all stored entries | Detailed relationship tables | 1 | 10955 |
| Shared starting estimate | Learned baseline | 1 | 1 |
| Empty cells | Empty cells | 1 | 17 |
| Available directions before spawn | Available moves | 1 | 5 |
| Which directions are available before spawn | Available moves | 1 | 16 |
| Next-slide merges before spawn: UP | Merge opportunities | 1 | 9 |
| Next-slide merges before spawn: RIGHT | Merge opportunities | 1 | 9 |
| Next-slide merges before spawn: DOWN | Merge opportunities | 1 | 9 |
| Next-slide merges before spawn: LEFT | Merge opportunities | 1 | 9 |
| Next-slide points before spawn: UP | Merge opportunities | 1 | 65 |
| Next-slide points before spawn: RIGHT | Merge opportunities | 1 | 65 |
| Next-slide points before spawn: DOWN | Merge opportunities | 1 | 65 |
| Next-slide points before spawn: LEFT | Merge opportunities | 1 | 65 |
| Equal pairs in a row with 0 intervening tiles | Equal-tile separation | 1 | 25 |
| Equal pairs in a row with 1 intervening tiles | Equal-tile separation | 1 | 25 |
| Equal pairs in a row with 2 intervening tiles | Equal-tile separation | 1 | 25 |
| Equal pairs in a column with 0 intervening tiles | Equal-tile separation | 1 | 25 |
| Equal pairs in a column with 1 intervening tiles | Equal-tile separation | 1 | 25 |
| Equal pairs in a column with 2 intervening tiles | Equal-tile separation | 1 | 25 |
| Tile at r1c1 (corner) | Tile positions | 1 | 63 |
| Tile at r1c2 (edge) | Tile positions | 1 | 63 |
| Tile at r1c3 (edge) | Tile positions | 1 | 63 |
| Tile at r1c4 (corner) | Tile positions | 1 | 63 |
| Tile at r2c1 (edge) | Tile positions | 1 | 63 |
| Tile at r2c2 (interior) | Tile positions | 1 | 63 |
| Tile at r2c3 (interior) | Tile positions | 1 | 63 |
| Tile at r2c4 (edge) | Tile positions | 1 | 63 |
| Tile at r3c1 (edge) | Tile positions | 1 | 63 |
| Tile at r3c2 (interior) | Tile positions | 1 | 63 |
| Tile at r3c3 (interior) | Tile positions | 1 | 63 |
| Tile at r3c4 (edge) | Tile positions | 1 | 63 |
| Tile at r4c1 (corner) | Tile positions | 1 | 63 |
| Tile at r4c2 (edge) | Tile positions | 1 | 63 |
| Tile at r4c3 (edge) | Tile positions | 1 | 63 |
| Tile at r4c4 (corner) | Tile positions | 1 | 63 |
| Nearest equal tile from r1c1 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r1c2 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r1c3 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r1c4 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r2c1 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r2c2 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r2c3 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r2c4 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r3c1 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r3c2 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r3c3 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r3c4 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r4c1 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r4c2 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r4c3 | Equal-tile separation | 1 | 5 |
| Nearest equal tile from r4c4 | Equal-tile separation | 1 | 5 |
| Count of 2 tiles | Tile counts | 1 | 17 |
| Count of 4 tiles | Tile counts | 1 | 17 |
| Count of 8 tiles | Tile counts | 1 | 17 |
| Count of 16 tiles | Tile counts | 1 | 17 |
| Count of 32 tiles | Tile counts | 1 | 17 |
| Count of 64 tiles | Tile counts | 1 | 17 |
| Count of 128 tiles | Tile counts | 1 | 17 |
| Count of 256 tiles | Tile counts | 1 | 17 |
| Count of 512 tiles | Tile counts | 1 | 17 |
| Count of 1024 tiles | Tile counts | 1 | 17 |
| Count of 2048 tiles | Tile counts | 1 | 17 |
| Count of 4096 tiles | Tile counts | 1 | 17 |
| Count of 8192 tiles | Tile counts | 1 | 17 |
| Count of 16384 tiles | Tile counts | 1 | 17 |
| Count of 32768 tiles | Tile counts | 1 | 17 |
| Count of 65536 tiles | Tile counts | 1 | 17 |
| Count of 131072 tiles | Tile counts | 1 | 17 |
| Count of 262144 tiles | Tile counts | 1 | 17 |
| Count of 524288 tiles | Tile counts | 1 | 17 |
| Count of 1048576 tiles | Tile counts | 1 | 17 |
| Count of 2097152 tiles | Tile counts | 1 | 17 |
| Count of 4194304 tiles | Tile counts | 1 | 17 |
| Count of 8388608 tiles | Tile counts | 1 | 17 |
| Count of 16777216 tiles | Tile counts | 1 | 17 |
| Count of 33554432 tiles | Tile counts | 1 | 17 |
| Count of 67108864 tiles | Tile counts | 1 | 17 |
| Count of 134217728 tiles | Tile counts | 1 | 17 |
| Count of 268435456 tiles | Tile counts | 1 | 17 |
| Count of 536870912 tiles | Tile counts | 1 | 17 |
| Count of 1073741824 tiles | Tile counts | 1 | 17 |
| Count of 2147483648 tiles | Tile counts | 1 | 17 |
| Count of 4294967296 tiles | Tile counts | 1 | 17 |
| Count of 8589934592 tiles | Tile counts | 1 | 17 |
| Count of 17179869184 tiles | Tile counts | 1 | 17 |
| Count of 34359738368 tiles | Tile counts | 1 | 17 |
| Count of 68719476736 tiles | Tile counts | 1 | 17 |
| Count of 137438953472 tiles | Tile counts | 1 | 17 |
| Count of 274877906944 tiles | Tile counts | 1 | 17 |
| Count of 549755813888 tiles | Tile counts | 1 | 17 |
| Count of 1099511627776 tiles | Tile counts | 1 | 17 |
| Count of 2199023255552 tiles | Tile counts | 1 | 17 |
| Count of 4398046511104 tiles | Tile counts | 1 | 17 |
| Count of 8796093022208 tiles | Tile counts | 1 | 17 |
| Count of 17592186044416 tiles | Tile counts | 1 | 17 |
| Count of 35184372088832 tiles | Tile counts | 1 | 17 |
| Count of 70368744177664 tiles | Tile counts | 1 | 17 |
| Count of 140737488355328 tiles | Tile counts | 1 | 17 |
| Count of 281474976710656 tiles | Tile counts | 1 | 17 |
| Count of 562949953421312 tiles | Tile counts | 1 | 17 |
| Count of 1125899906842624 tiles | Tile counts | 1 | 17 |
| Count of 2251799813685248 tiles | Tile counts | 1 | 17 |
| Count of 4503599627370496 tiles | Tile counts | 1 | 17 |
| Count of 9007199254740992 tiles | Tile counts | 1 | 17 |
| Count of 18014398509481984 tiles | Tile counts | 1 | 17 |
| Count of 36028797018963968 tiles | Tile counts | 1 | 17 |
| Count of 72057594037927936 tiles | Tile counts | 1 | 17 |
| Count of 144115188075855872 tiles | Tile counts | 1 | 17 |
| Count of 288230376151711744 tiles | Tile counts | 1 | 17 |
| Count of 576460752303423488 tiles | Tile counts | 1 | 17 |
| Count of 1152921504606846976 tiles | Tile counts | 1 | 17 |
| Count of 2305843009213693952 tiles | Tile counts | 1 | 17 |
| Count of 4611686018427387904 tiles | Tile counts | 1 | 17 |
| Neighbours r1c1 / r1c2 | Neighbour values | 1 | 126 |
| Neighbours r1c2 / r1c3 | Neighbour values | 1 | 126 |
| Neighbours r1c3 / r1c4 | Neighbour values | 1 | 126 |
| Neighbours r2c1 / r2c2 | Neighbour values | 1 | 126 |
| Neighbours r2c2 / r2c3 | Neighbour values | 1 | 126 |
| Neighbours r2c3 / r2c4 | Neighbour values | 1 | 126 |
| Neighbours r3c1 / r3c2 | Neighbour values | 1 | 126 |
| Neighbours r3c2 / r3c3 | Neighbour values | 1 | 126 |
| Neighbours r3c3 / r3c4 | Neighbour values | 1 | 126 |
| Neighbours r4c1 / r4c2 | Neighbour values | 1 | 126 |
| Neighbours r4c2 / r4c3 | Neighbour values | 1 | 126 |
| Neighbours r4c3 / r4c4 | Neighbour values | 1 | 126 |
| Neighbours r1c1 / r2c1 | Neighbour values | 1 | 126 |
| Neighbours r2c1 / r3c1 | Neighbour values | 1 | 126 |
| Neighbours r3c1 / r4c1 | Neighbour values | 1 | 126 |
| Neighbours r1c2 / r2c2 | Neighbour values | 1 | 126 |
| Neighbours r2c2 / r3c2 | Neighbour values | 1 | 126 |
| Neighbours r3c2 / r4c2 | Neighbour values | 1 | 126 |
| Neighbours r1c3 / r2c3 | Neighbour values | 1 | 126 |
| Neighbours r2c3 / r3c3 | Neighbour values | 1 | 126 |
| Neighbours r3c3 / r4c3 | Neighbour values | 1 | 126 |
| Neighbours r1c4 / r2c4 | Neighbour values | 1 | 126 |
| Neighbours r2c4 / r3c4 | Neighbour values | 1 | 126 |
| Neighbours r3c4 / r4c4 | Neighbour values | 1 | 126 |
| Space beside r1c1 | Empty cells | 1 | 6 |
| Space beside r1c2 | Empty cells | 1 | 6 |
| Space beside r1c3 | Empty cells | 1 | 6 |
| Space beside r1c4 | Empty cells | 1 | 6 |
| Space beside r2c1 | Empty cells | 1 | 6 |
| Space beside r2c2 | Empty cells | 1 | 6 |
| Space beside r2c3 | Empty cells | 1 | 6 |
| Space beside r2c4 | Empty cells | 1 | 6 |
| Space beside r3c1 | Empty cells | 1 | 6 |
| Space beside r3c2 | Empty cells | 1 | 6 |
| Space beside r3c3 | Empty cells | 1 | 6 |
| Space beside r3c4 | Empty cells | 1 | 6 |
| Space beside r4c1 | Empty cells | 1 | 6 |
| Space beside r4c2 | Empty cells | 1 | 6 |
| Space beside r4c3 | Empty cells | 1 | 6 |
| Space beside r4c4 | Empty cells | 1 | 6 |
| Row 1: empty cells | Space distribution | 1 | 5 |
| Row 1: gaps between tiles | Space distribution | 1 | 3 |
| Row 1: increases | Row and column arrangement | 1 | 4 |
| Row 1: decreases | Row and column arrangement | 1 | 4 |
| Row 1: changes between increasing/decreasing | Row and column arrangement | 1 | 3 |
| Row 2: empty cells | Space distribution | 1 | 5 |
| Row 2: gaps between tiles | Space distribution | 1 | 3 |
| Row 2: increases | Row and column arrangement | 1 | 4 |
| Row 2: decreases | Row and column arrangement | 1 | 4 |
| Row 2: changes between increasing/decreasing | Row and column arrangement | 1 | 3 |
| Row 3: empty cells | Space distribution | 1 | 5 |
| Row 3: gaps between tiles | Space distribution | 1 | 3 |
| Row 3: increases | Row and column arrangement | 1 | 4 |
| Row 3: decreases | Row and column arrangement | 1 | 4 |
| Row 3: changes between increasing/decreasing | Row and column arrangement | 1 | 3 |
| Row 4: empty cells | Space distribution | 1 | 5 |
| Row 4: gaps between tiles | Space distribution | 1 | 3 |
| Row 4: increases | Row and column arrangement | 1 | 4 |
| Row 4: decreases | Row and column arrangement | 1 | 4 |
| Row 4: changes between increasing/decreasing | Row and column arrangement | 1 | 3 |
| Column 1: empty cells | Space distribution | 1 | 5 |
| Column 1: gaps between tiles | Space distribution | 1 | 3 |
| Column 1: increases | Row and column arrangement | 1 | 4 |
| Column 1: decreases | Row and column arrangement | 1 | 4 |
| Column 1: changes between increasing/decreasing | Row and column arrangement | 1 | 3 |
| Column 2: empty cells | Space distribution | 1 | 5 |
| Column 2: gaps between tiles | Space distribution | 1 | 3 |
| Column 2: increases | Row and column arrangement | 1 | 4 |
| Column 2: decreases | Row and column arrangement | 1 | 4 |
| Column 2: changes between increasing/decreasing | Row and column arrangement | 1 | 3 |
| Column 3: empty cells | Space distribution | 1 | 5 |
| Column 3: gaps between tiles | Space distribution | 1 | 3 |
| Column 3: increases | Row and column arrangement | 1 | 4 |
| Column 3: decreases | Row and column arrangement | 1 | 4 |
| Column 3: changes between increasing/decreasing | Row and column arrangement | 1 | 3 |
| Column 4: empty cells | Space distribution | 1 | 5 |
| Column 4: gaps between tiles | Space distribution | 1 | 3 |
| Column 4: increases | Row and column arrangement | 1 | 4 |
| Column 4: decreases | Row and column arrangement | 1 | 4 |
| Column 4: changes between increasing/decreasing | Row and column arrangement | 1 | 3 |
| Tiles that change cell | Tile movement | 1 | 17 |
| Total cells travelled by tiles | Tile movement | 1 | 49 |
| Tiles that stay in their cell | Tile movement | 1 | 17 |
| Merges made by this move | Merge results | 1 | 9 |
| New merged tile at r1c1 | Merge results | 1 | 63 |
| New merged tile at r1c2 | Merge results | 1 | 63 |
| New merged tile at r1c3 | Merge results | 1 | 63 |
| New merged tile at r1c4 | Merge results | 1 | 63 |
| New merged tile at r2c1 | Merge results | 1 | 63 |
| New merged tile at r2c2 | Merge results | 1 | 63 |
| New merged tile at r2c3 | Merge results | 1 | 63 |
| New merged tile at r2c4 | Merge results | 1 | 63 |
| New merged tile at r3c1 | Merge results | 1 | 63 |
| New merged tile at r3c2 | Merge results | 1 | 63 |
| New merged tile at r3c3 | Merge results | 1 | 63 |
| New merged tile at r3c4 | Merge results | 1 | 63 |
| New merged tile at r4c1 | Merge results | 1 | 63 |
| New merged tile at r4c2 | Merge results | 1 | 63 |
| New merged tile at r4c3 | Merge results | 1 | 63 |
| New merged tile at r4c4 | Merge results | 1 | 63 |
| Mean available directions after spawn | Effects of the next tile | 1 | 5 |
| Minimum available directions after spawn | Effects of the next tile | 1 | 5 |
| Maximum available directions after spawn | Effects of the next tile | 1 | 5 |
| Chance of game over after spawn | Effects of the next tile | 1 | 11 |
| Chance direction is available after spawn: UP | Effects of the next tile | 1 | 11 |
| Chance direction is available after spawn: RIGHT | Effects of the next tile | 1 | 11 |
| Chance direction is available after spawn: DOWN | Effects of the next tile | 1 | 11 |
| Chance direction is available after spawn: LEFT | Effects of the next tile | 1 | 11 |
| Mean merges after spawn: UP | Effects of the next tile | 1 | 9 |
| Mean merges after spawn: RIGHT | Effects of the next tile | 1 | 9 |
| Mean merges after spawn: DOWN | Effects of the next tile | 1 | 9 |
| Mean merges after spawn: LEFT | Effects of the next tile | 1 | 9 |
| Chance of at least one merge after spawn: UP | Effects of the next tile | 1 | 11 |
| Chance of at least one merge after spawn: RIGHT | Effects of the next tile | 1 | 11 |
| Chance of at least one merge after spawn: DOWN | Effects of the next tile | 1 | 11 |
| Chance of at least one merge after spawn: LEFT | Effects of the next tile | 1 | 11 |
| Mean next-slide points after spawn: UP | Effects of the next tile | 1 | 65 |
| Mean next-slide points after spawn: RIGHT | Effects of the next tile | 1 | 65 |
| Mean next-slide points after spawn: DOWN | Effects of the next tile | 1 | 65 |
| Mean next-slide points after spawn: LEFT | Effects of the next tile | 1 | 65 |
| Immediate points | Immediate points | 1 | 65 |
| Empty cells with available directions | Space with available moves | 5 | 85 |
| Tile value and separation at r1c1 (corner) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r1c2 (edge) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r1c3 (edge) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r1c4 (corner) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r2c1 (edge) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r2c2 (interior) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r2c3 (interior) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r2c4 (edge) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r3c1 (edge) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r3c2 (interior) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r3c3 (interior) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r3c4 (edge) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r4c1 (corner) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r4c2 (edge) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r4c3 (edge) | Tile position with equal-tile separation | 5 | 315 |
| Tile value and separation at r4c4 (corner) | Tile position with equal-tile separation | 5 | 315 |
| Merges and next-tile chance: UP | Merge opportunities with next-tile effects | 11 | 99 |
| Merges and next-tile chance: RIGHT | Merge opportunities with next-tile effects | 11 | 99 |
| Merges and next-tile chance: DOWN | Merge opportunities with next-tile effects | 11 | 99 |
| Merges and next-tile chance: LEFT | Merge opportunities with next-tile effects | 11 | 99 |
| Preview UP: Move available | Conditional next-move preview | 1 | 2 |
| Preview UP: Largest merge | Conditional next-move preview | 1 | 17 |
| Preview UP: Merge points | Conditional next-move preview | 1 | 17 |
| Preview UP: Change in empty cells | Conditional next-move preview | 1 | 17 |
| Preview UP: Change in equal neighbours | Conditional next-move preview | 1 | 17 |
| Preview UP: Change in one-stage neighbours | Conditional next-move preview | 1 | 17 |
| Preview UP: Largest-tile borders | Conditional next-move preview | 1 | 3 |
| Preview UP: Merge-gap spawn exposure | Conditional next-move preview | 1 | 17 |
| Preview UP: Merge size with gap exposure | Conditional next-move preview | 1 | 17 |
| Preview UP: Change in neighbour differences | Conditional next-move preview | 1 | 17 |
| Preview RIGHT: Move available | Conditional next-move preview | 1 | 2 |
| Preview RIGHT: Largest merge | Conditional next-move preview | 1 | 17 |
| Preview RIGHT: Merge points | Conditional next-move preview | 1 | 17 |
| Preview RIGHT: Change in empty cells | Conditional next-move preview | 1 | 17 |
| Preview RIGHT: Change in equal neighbours | Conditional next-move preview | 1 | 17 |
| Preview RIGHT: Change in one-stage neighbours | Conditional next-move preview | 1 | 17 |
| Preview RIGHT: Largest-tile borders | Conditional next-move preview | 1 | 3 |
| Preview RIGHT: Merge-gap spawn exposure | Conditional next-move preview | 1 | 17 |
| Preview RIGHT: Merge size with gap exposure | Conditional next-move preview | 1 | 17 |
| Preview RIGHT: Change in neighbour differences | Conditional next-move preview | 1 | 17 |
| Preview DOWN: Move available | Conditional next-move preview | 1 | 2 |
| Preview DOWN: Largest merge | Conditional next-move preview | 1 | 17 |
| Preview DOWN: Merge points | Conditional next-move preview | 1 | 17 |
| Preview DOWN: Change in empty cells | Conditional next-move preview | 1 | 17 |
| Preview DOWN: Change in equal neighbours | Conditional next-move preview | 1 | 17 |
| Preview DOWN: Change in one-stage neighbours | Conditional next-move preview | 1 | 17 |
| Preview DOWN: Largest-tile borders | Conditional next-move preview | 1 | 3 |
| Preview DOWN: Merge-gap spawn exposure | Conditional next-move preview | 1 | 17 |
| Preview DOWN: Merge size with gap exposure | Conditional next-move preview | 1 | 17 |
| Preview DOWN: Change in neighbour differences | Conditional next-move preview | 1 | 17 |
| Preview LEFT: Move available | Conditional next-move preview | 1 | 2 |
| Preview LEFT: Largest merge | Conditional next-move preview | 1 | 17 |
| Preview LEFT: Merge points | Conditional next-move preview | 1 | 17 |
| Preview LEFT: Change in empty cells | Conditional next-move preview | 1 | 17 |
| Preview LEFT: Change in equal neighbours | Conditional next-move preview | 1 | 17 |
| Preview LEFT: Change in one-stage neighbours | Conditional next-move preview | 1 | 17 |
| Preview LEFT: Largest-tile borders | Conditional next-move preview | 1 | 3 |
| Preview LEFT: Merge-gap spawn exposure | Conditional next-move preview | 1 | 17 |
| Preview LEFT: Merge size with gap exposure | Conditional next-move preview | 1 | 17 |
| Preview LEFT: Change in neighbour differences | Conditional next-move preview | 1 | 17 |

## A bounded next learning investigation

First choose one surprising preference from this overview. Then inspect its contribution alongside the other terms in saved moves. Only if that identifies a concrete mismatch should we propose one change, its expected effect, a fixed compute budget, and a separate playing-strength test. Better-looking coefficients or more accurate score estimates alone do not establish stronger play. This report makes no change to training.
