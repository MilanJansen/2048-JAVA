# Learning-ceiling investigation, 5 September 2026

Status: experiments in progress; no candidate has been promoted to the desktop default.

## Starting point

All new experiments load `runs/ab-v11-9582-plus2000/latest.model`, at 11,582 games.
Its SHA-256 is `30b9913a629451a6916e97c28789f2f5feb22965bc7aa0b5166b999d02e864ae`.
The user's saved runs are read only. Outputs are isolated under `target/ceiling-probe`.

The earlier 2,000-seed audit put this policy at 29,768 points, with an opening
prediction of 238,742. Its guaranteed-ending estimate was 4,291 for an actual
remaining reward of about five points. The terminal estimate improved from v8
but remains substantially wrong. The earlier experiment does not establish a hard
ceiling; it shows slow progress and persistent miscalibration.

Code inspection found that most replay targets are one-step predictions, with
undiscounted reward and a reference model synchronized every 128 optimizer batches.
Event traces last at most 16 moves and stop when the current greedy policy differs
from recorded play. These are plausible limits on propagating late score evidence,
not proof of a single cause.

## Small continuation screen

Each variant trained for 250 additional games from the same saved learner and game
seed stream. Detailed review recording was disabled equally. Policies then played
256 frozen games from root seed `2026090501`, with independent spawn/action RNGs and
no learning or deliberate exploration. Different policies encounter different
boards even with common seeds. The evaluation seeds are now development data.

The lambda variants computed undiscounted lambda returns (lambda 0.99) in a single
backward pass through each newly completed, fully non-exploratory NONE game. Targets
used the predictions recorded while that game's policy was frozen and expired
after its updates. They replaced a bounded number of existing samples; no extra
optimizer batches, strategic bonuses, or terminal penalties were introduced.

| Variant | Frozen mean | Difference from control, approximate paired 95% interval | Opening estimate | Final-move estimate | Active ms/move |
| --- | ---: | ---: | ---: | ---: | ---: |
| Unchanged v11 | 30,856 | — | 241,675 | 13,887 | 0.8970 |
| Reference sync every 2,048 batches | 30,494 | -362 ±2,060 | 239,763 | 17,293 | 0.9021 |
| 32 lambda samples per eligible game | 29,344 | -1,513 ±2,107 | 229,656 | 7,865 | 0.9094 |
| 128 lambda samples per eligible game | 29,025 | -1,831 ±1,935 | 198,251 | -17,375 | 0.9015 |

None demonstrates stronger play. The larger lambda update reduced opening
inflation while creating strongly negative ending estimates. This is evidence
against using calibration improvement alone as an acceptance criterion. Runtime
was measured with four concurrent processes; these figures do not prove small
speed differences. Each experiment used only one training continuation.

## Absolute-return fitting across many frozen games

A separate probe collected 128 games from the unchanged actor, with game root
`2026090511`. Each fitting batch took one actual remaining-score target from each
of 32 distinct games. This removes the single-game domination present in the old
v9 update. It also removes bootstrapped targets during the fit. The same 256
development evaluation seeds measured checkpoints after fixed fitting budgets.

| Fitting batches | Frozen mean | Opening estimate | Final-move estimate |
| --- | ---: | ---: | ---: |
| 0, unchanged source | 29,634 | 238,737 | 13,714 |
| 512 | 12,850 | 66,244 | -122,072 |
| 2,048 | 15,095 | 53,264 | -110,451 |
| 8,192 | 11,906 | 38,313 | -86,877 |

Rejected. Broader outcome sampling alone does not fix the learning problem.
Corrections to shared features can damage relative action rankings, and fitting
only actions from the old policy leaves uncertainty about unchosen alternatives.
Those are explanations consistent with this experiment, not separately isolated
causal findings. A better opening estimate clearly did not imply better play.

## Direct comparisons of real alternative continuations

The frozen actor supplied 128 sampled positions. For every legal first move, eight
independent stochastic continuations were played to game over; corresponding
alternatives shared random seeds. Actual score differences supplied 602 comparison
targets. Collection used 3,392,834 simulated moves and 209.1 seconds locally.

Fitting used paired feature differences, with matched gradient normalization so
features identical between the two actions cancel. This preserves the shared
baseline rather than correcting it as though it distinguished the moves. The
existing named facts and relationships supply all learned preferences.

| Fitting batches | Frozen mean | Opening estimate | Final-move estimate |
| --- | ---: | ---: | ---: |
| 512 | 27,894 | 238,568 | 13,438 |
| 2,048 | 22,054 | 238,178 | 18,541 |
| 8,192 | 14,621 | 237,410 | 31,872 |

Rejected. Aggressively fitting this small set of noisy comparisons does not
generalize to stronger play. It avoids the global calibration collapse but is
not a successful policy improvement. More fitting is not a substitute for more
independent evidence or an adequate representation.

The rollout-based policy-improvement idea has precedent in
[Lagoudakis and Parr's policy-iteration work](https://www.ijcai.org/Proceedings/03/Papers/228.pdf).
This probe uses custom additive difference regression, not their classifier or
their theoretical setting. Their results do not guarantee improvement here.

## Stage-dependent representation

The next screen adds zero-initialized copies of the relational facts conditioned
on the largest tile before the move. All existing weights stay in place, and
initial predictions are unchanged. The same neighbour or movement pattern can
then acquire different corrections at different game stages. This describes
context; it assigns no desired value to corners, neighbours, or any strategy.

| Variant after 250 games | Frozen mean | Opening estimate | Final-move estimate | Active ms/move |
| --- | ---: | ---: | ---: | ---: |
| Stage-dependent relationships | 30,307 | 243,642 | 15,959 | 1.3834 |
| Stage-dependent relationships plus 128 lambda samples | 26,043 | 206,269 | -15,513 | 1.3901 |

Neither candidate earns promotion. The larger representation adds approximately
54% to the observed per-move runtime versus the small-screen control. Processes
ran in different groups, so this is not a tightly controlled benchmark; the cost
is large enough to matter and comes without demonstrated stronger play.

## Separating the common score baseline from move preferences

The final probe uses a separate state-value table, identical across all actions
on the same board, and centers the old additive predictions across legal moves.
The starting action preferences are preserved. The new baseline fits actual
returns across 128 frozen games, accounting for the chosen action's centered
preference. During subsequent training, its completed-game feedback is restricted
to newly completed NONE games and 32 samples per game. Action-preference updates
use centered feature differences and actual one-step/event score targets.

The baseline warmup passed the important first gate: every score in the 256-game
development evaluation stayed identical (mean 29,634). Opening estimates changed
from 238,737 in the original raw model to 26,409 with the fitted baseline. Mean
final-move estimates were 6,668, so endpoint calibration is still imperfect.

Pending: the 250-game continuation. Better calibration is not evidence of stronger
play, and this probe has not been promoted.
