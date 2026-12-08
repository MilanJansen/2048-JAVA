# V11 direct-event replay: controlled v8 continuation

## Decision

V11 is available as an explicit experimental fork for trained v8 models. It is safe in the tested 3,000-game continuation and substantially improves value calibration near game over. In the later paired 2,000-game continuation, v11 improved significantly from its own starting policy while v8 remained flat, but the two final policies were still statistically tied. Fresh runs remain v10, and ordinary resume keeps the saved learner unchanged.

Do not assume `best.model` is the strongest saved policy in these runs. Repeatedly selecting the maximum result on the same 32 validation seeds overfit that small set: v11's selected game-9,800 model was weaker than its final game-11,582 model on the independent 2,000-seed audit. Until model selection is revised, use `latest.model` or run a separate common-seed audit before choosing a historical checkpoint.

## Change under test

The fork keeps every learned weight, activation count, optimizer counter, replay store, random-generator state, game/evaluation history, and board prediction from v8. It changes how the two existing event slots are used:

- one slot requests the actual retained event move;
- one slot samples a bounded preparation sequence;
- preparation sequences stop before each recorded exploratory decision.

No complete-game return target is used. Official points from real transitions remain the only reward. There is no terminal penalty, strategy bonus, spawn enumeration, extra optimizer batch, or larger update bound. The imagined preview move remains decision information and is never stored as experience.

The explicit `upgrade-events` command and **Experimental v11 event replay...** desktop action create a new folder. The source checkpoint is not modified. The fork writes `event-upgrade.txt` with its provenance and settings.

## Method

The candidate was forked from the user's preserved v8 checkpoint at game 8,582:

`runs/experiment-20260904-154307_new-fast-20260904-202843-631/checkpoints/game-0008582.model`

Its SHA-256 is `d43165cfc6f1065ecb4d37c28ed048d465b7d9fa8f5d22acc3d5efc81991c0aa`. The candidate then trained for 1,000 games to game 9,582. The comparison v8 continuation is the user's already completed review fork over the same training-age interval. All 1,000 corresponding games used the same game seeds because the fork preserves the separate game-seed generator. The resulting boards are not identical after the policies choose different moves. Exploration-group assignments matched in 546 games and then diverged because different trajectory lengths consume the exploration scheduler differently.

Frozen comparison then used 500 new common game seeds from root `2026090481`. Each saved policy saw exactly the same evaluation seeds, with no learning or deliberate exploration. Paired margins below are approximate 95% normal intervals over those seeds. They do not include variation between independently repeated training runs.

## Frozen playing strength

| Checkpoint | Training games | Mean score | Approx. individual margin | Below 5,000 | Reached 2,048 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Common starting v8 | 8,582 | 28,491 | +/-1,007 | 1/500 | 344/500 |
| V8 best | 9,300 | 29,719 | +/-1,060 | 0/500 | 355/500 |
| V8 final | 9,582 | 28,367 | +/-1,058 | 2/500 | 325/500 |
| V11 best | 9,200 | 29,005 | +/-1,090 | 2/500 | 340/500 |
| V11 final | 9,582 | 28,586 | +/-1,057 | 0/500 | 334/500 |

| Paired comparison | Mean difference | Approx. paired margin | Wins / ties / losses |
| --- | ---: | ---: | ---: |
| V11 best minus start | +514 | +/-1,459 | 234 / 0 / 266 |
| V8 best minus start | +1,228 | +/-1,504 | 263 / 1 / 236 |
| V11 best minus v8 best | -714 | +/-1,504 | 236 / 0 / 264 |
| V11 final minus v8 final | +219 | +/-1,439 | 247 / 2 / 251 |

All playing-strength intervals include zero. This experiment supports stability, not superiority. Selecting `best.model` using the built-in 32 fixed validation games also creates selection bias, so the separately seeded 500-game audit is the relevant final measurement.

## Calibration and learned behaviour

| Checkpoint | Opening estimate | Final-move estimate | Guaranteed-ending estimate | Actual guaranteed-ending reward |
| --- | ---: | ---: | ---: | ---: |
| Start v8 | 204,475 | 52,692 | 45,821 | 4.5 |
| V8 best | 225,799 | 55,586 | 47,020 | 4.8 |
| V8 final | 236,975 | 61,477 | 54,439 | 4.6 |
| V11 best | 200,023 | 21,779 | 14,682 | 4.7 |
| V11 final | 203,785 | 19,392 | 10,837 | 6.6 |

V8's absolute value scale continued to inflate even when its playing strength did not. V11 largely stopped the opening estimate from drifting and reduced its guaranteed-ending estimate by about 69% relative to v8 best and 80% relative to v8 final. The remaining estimate is still far too high, so calibration is improved rather than solved.

Corner behaviour did not show a consistent regression or improvement. Largest-in-corner rates were 49.15% for v8 best, 52.14% for v11 best, 50.64% for v8 final, and 47.96% for v11 final. V11 best dislodged a retainable corner anchor 3.15% of the time versus 2.99% for v8 best. These rates describe positions encountered under different policies and are diagnostics, not independent trials or programmed objectives.

## Training distribution and runtime

Across the 1,000 candidate games, v11 averaged 26,377 overall and 28,576 over 690 NONE games. The historical v8 continuation averaged 26,977 overall and 28,758 over 706 NONE games. Corresponding games share their game seed, but their exploration groups and played trajectories can differ, so these descriptive training means are supporting evidence rather than the final paired strength test.

V11 observed 1,387,288 moves in about 16.44 additional active minutes, approximately 0.711 ms per move including its scheduled evaluations and checkpoints. The historical v8 continuation observed 1,413,810 moves in 19.69 minutes, about 0.836 ms per move. System load was not controlled, so this does not prove a speedup; it does rule out the feared large slowdown in this run. V11 used 130,372 direct event samples, recorded 8,730 exploration boundaries, and used zero complete-game return samples.

## Artifacts and limits

The experimental candidate and raw 500-game audits are under `target/v11-comparison`. The user v8 runs were read only. Regression coverage passed 80,454 checks before the long continuation, including an exact round trip and unchanged predictions at the fork boundary.

One continuation cannot estimate average learning benefit across training seeds. The next useful experiment is another fork from the same v8 checkpoint with a different training seed sequence, followed by a prespecified common-seed audit. A second algorithm change should not be mixed into that repetition. In particular, a slower target-network synchronization interval remains a separate hypothesis for broad bootstrap drift.

## Paired continuation from game 9,582 to 11,582

The user continued both saved game-9,582 policies for another 2,000 games. All 2,000 corresponding training games used the same game seed. Exploration assignments matched in 1,064 games and diverged in the others as different trajectory lengths consumed the separate exploration scheduler differently.

Across these training games, v8 averaged 27,998 overall and 29,964 over 1,432 NONE games. V11 averaged 27,339 overall and 29,291 over 1,369 NONE games. V8 produced more >=40,000-point and 4,096-tile games; v11 had no training game below 5,000 versus six for v8. These are descriptive outcomes because policy choices and exploration assignments diverge.

Final policy measurement used 2,000 new common frozen seeds from root `2026090483`:

| Policy | Mean | Approx. individual margin | Below 5,000 | Reached 2,048 | Reached 4,096 |
| --- | ---: | ---: | ---: | ---: | ---: |
| V8 at 9,582 | 29,921 | +/-547 | 3 | 1,380 | 228 |
| V8 at 11,582 | 30,077 | +/-543 | 4 | 1,398 | 232 |
| V11 at 9,582 | 28,707 | +/-498 | 3 | 1,375 | 156 |
| V11 at 11,582 | 29,768 | +/-524 | 2 | 1,447 | 194 |

V8 changed by **+157 +/-773** paired points, consistent with no improvement. V11 changed by **+1,062 +/-720**, a positive paired improvement on this evaluation set. Its median score rose from 28,290 to 31,314, >=40,000 scores rose from 164 to 206, and 4,096 tiles rose from 156 to 194. The final v11-minus-v8 difference was **-309 +/-735**, with 983 wins, two ties, and 1,015 losses: the final policies remain statistically tied. The change in the v11-versus-v8 gap was +905 +/-1,030, which does not independently establish that the algorithms have different expected learning rates.

Independent 1,000-seed milestones show the gap closing rather than a single final spike. At game 10,500, v11-minus-v8 was -873 +/-1,047; at game 11,000 it was +198 +/-1,078. V11's improvement from its own starting policy was -4 +/-991 at game 10,500 and +703 +/-1,000 at game 11,000 before reaching the significant +1,062 result at game 11,582.

Strategy diagnostics moved in the desired direction for v11. Largest-in-corner rose from 48.63% to 50.59%, retainable-corner dislodging fell from 3.37% to 3.07%, and loss of an equal/one-stage neighbour fell from 2.14% to 1.96%. V8's corner rate fell from 51.53% to 49.62% over the same interval. These are encountered-position rates, so they support the policy audit but are not independent causal trials.

V11's guaranteed-terminal estimate fell from 11,306 to 4,291 while the exact remaining reward stayed near five points. V8 remained inflated at 53,611 to 54,778. Opening estimates still inflated in both models: v11 rose from 203,794 to 238,742 and v8 from 236,952 to 289,283. Direct event replay therefore fixes the local ending anchor much more effectively than the model's broad value scale.

The 32-seed checkpoint selector chose v11 game 9,800 after observing 34,286 on its reused validation seeds. On the new 2,000-seed audit that checkpoint averaged 29,010, while v11 final averaged 29,768; final minus selected-best was **+759 +/-733** paired points. V8's selected game-11,400 policy and final policy both averaged 30,077 on the audit. This demonstrates selection overfitting in v11 and makes robust checkpoint selection a prerequisite for relying on `best.model`.
