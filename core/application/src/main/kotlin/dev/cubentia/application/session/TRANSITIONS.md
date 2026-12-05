# Session transitions (normative)

What each `SessionEvent` does to a `LearningSession` in **virtual mode** (AD-3). `TransitionsTableTest`
parses the table below and checks every row against `reduce()`; a `SessionEvent` type without a row,
or a row naming no type, fails the build. Physical-mode rows (`expected`, `observed`) arrive with Epic 8.

Columns:

- **Mutates** — the fields the event may change, from `session` (the session's kind, its Lesson and
  tutor configuration or its Solution, its `adaptiveAssistance` flag, and its entry state),
  `virtual` (the current Cube State), `pending` (the reset confirmation awaiting the Learner) and
  `tutor` (`teachingMode`, `noticeStep`, `revealRequested`, `hintRung`, `hintsUsed`, `attemptOpen`, `attemptAssistance`, `lastMoveFeedback`,
  `lastDiagnosis`, `guidedRecovery`, `stepMistakes`, `cleanSteps`, `cleanCredited`, `stepHelped`, `assistanceDismissed`, `demonstratedSteps`, `physicalSolveConfirmed`, `physicalSolveUnconfirmed`) and `checkpoint` (the Checkpoint history *Try again* returns to); `—` for none. Any
  change of `session`, `virtual` or the undo/redo history advances `revision` by exactly 1 and
  cancels a pending confirmation; a change of `pending`, `tutor` or `checkpoint` alone does not advance it.
- **Undoable** — `yes` when the event pushes a Move onto the undo history, so a following `Undo`
  returns `virtual` to where it was before the event.
- **Clears redo** — `yes` when nothing is left to redo whenever the event advances `revision`.

Every event other than `LessonStarted`, `PracticeStarted`, `SolvePlaybackStarted`, `SessionRestored` and `CheckpointRestored` leaves an idle state (no session)
unchanged. `SessionEnded` also leaves IDLE unchanged; otherwise it clears the session, advances revision once and closes an open attempt as ABANDONED. A result
(`ResetConfirmed`, `ResetDeclined`) whose `effectId` and `revision` do not match the pending
confirmation at the current revision changes nothing but `lastDiscarded`
(`EffectResultDiscarded`) and the last Move's feedback and Diagnosis, which it clears; a `ResetConfirmed` overtaken by a newer revision re-offers a fresh confirmation while unsaved
steps remain.

| Event | Mutates | Undoable | Clears redo |
|-------|---------|----------|-------------|
| CheckpointRestored | session, virtual, tutor, checkpoint | no | yes |
| CheckpointSaveFailed | — | no | no |
| CheckpointLoadFailed | — | no | no |
| SessionRestored | session, virtual, tutor, checkpoint | no | no |
| LessonStarted | session, virtual, pending, tutor, checkpoint | no | yes |
| PracticeStarted | session, virtual, pending, tutor, checkpoint | no | yes |
| SolvePlaybackStarted | session, virtual, pending, tutor, checkpoint | no | yes |
| SessionEnded | session, virtual, pending, tutor, checkpoint | no | yes |
| SolvePlaybackEnded | session, virtual, tutor | no | yes |
| MethodSolveDiscarded | — | no | no |
| MoveCommitted | virtual, pending, tutor, checkpoint | yes | yes |
| Undo | virtual, pending, tutor, checkpoint | no | no |
| Redo | virtual, pending, tutor, checkpoint | yes | no |
| Reset | pending, tutor, checkpoint | no | yes |
| ResetConfirmed | virtual, pending, tutor, checkpoint | no | yes |
| ResetDeclined | pending, tutor | no | no |
| TeachingModeChanged | tutor | no | no |
| RevealRequested | tutor | no | no |
| HintRequested | tutor | no | no |
| UsualHelpRequested | tutor | no | no |
| StepAdvanced | tutor | no | no |
| StepDemonstrated | tutor | no | no |
| RetryRequested | virtual, pending, tutor | no | yes |
| GuidedRecoveryRequested | tutor | no | no |
| RecoveryPlanned | tutor | no | no |
| RecoveryPlanFailed | tutor | no | no |
| ModeSwitched | session, pending, tutor | no | yes |
| PhysicalConfirmed | virtual, tutor, checkpoint | yes | yes |
| PhysicalSolveConfirmed | tutor | no | no |
| MismatchReported | tutor | no | no |
| AdoptObserved | session, virtual, pending, tutor | no | yes |
| EditorEntered | session, virtual, tutor, checkpoint | no | yes |
| SnapshotSaveFailed | — | no | no |
| SnapshotLoadFailed | — | no | no |
| QuickCheckRequested | tutor | no | no |
| QuickCheckObserved | tutor | no | no |
| QuickCheckCancelled | tutor | no | no |

Persistence failures (Story 6.1, AD-12, AD-16): `SessionHost` dispatches `SnapshotSaveFailed` when the
serial writer reports `SnapshotSave.Failed`, and `SnapshotLoadFailed` when the cold-start read reports
`SnapshotLoad.Failed` or throws. Neither changes anything, in any session (not even the last Move's
feedback): a failed save leaves the session running in memory and the next committed transition writes
again; a failed load leaves the state idle, so the Learner starts a fresh Lesson.

Ordinary `SessionEnded` writes an ended snapshot with the post-end revision and pending attempt rows; it deletes nothing. Failed end writes retry before every shared writer operation and on backgrounding until saved or superseded by a later successful snapshot save. Restore treats an ended latest row as no snapshot and still checks the Lesson Checkpoint. Only Reset progress deletes snapshots.

Solve Playback sessions (`SOLVE_PLAYBACK`, Story 3.6): `SolvePlaybackStarted(state, solution)`
starts a session whose entry and `virtual` are `state` and which holds `solution`, with no Lesson.
An active Lesson is suspended, closing its open attempt with ABANDONED and retaining its stored Checkpoint.
Like `LessonStarted` it keeps `teachingMode`, clears `noticeStep`, the reveal
and the last Move's feedback, cancels a pending confirmation and snaps the net to `state`. It applies
only when `solution` leaves `state` solved; an unverified Solution changes nothing. A playback
session also accepts `SolvePlaybackEnded`, which returns to IDLE with revision advanced once and
nextEffectId kept, without effects or presentation; outside playback this event changes nothing.
`SessionHost.endSolve` then reads the stored Checkpoint through the serial writer and restores it.
A playback session accepts `ModeSwitched` (Story 8.5: transitions directly to `PHYSICAL_PREDICTED`
on physical switch, or returns to `VIRTUAL` with `restoreNote` and `virtual := expected`),
`PhysicalConfirmed` (advances `expected` and `history` and clears `observed`), and in physical mode
`Undo` (reverts `expected` and `history` by one move). It also accepts
`LessonStarted` (which replaces it). `MoveCommitted`, `Redo`, `Reset`, the reset results and the tutor events leave it unchanged. Playback position and
speed belong to the `PlaybackController`, never to the session, and are never checkpointed (AD-20).

A change of Solution style restarts the playback with `SolvePlaybackStarted(restyle = true)` (PO 2026-12-03,
GH #508). When the session is a physical Solve Playback and `state` equals its Expected State, the start is a new
Solution for the same real cube: it keeps `syncState`, `observed`, `quickCheck` (with `unknownAfterMismatch`)
and `touchedSinceVerified`, drops the pending capture and the retry text (a dropped capture the Learner started
sets the retry text `msg.quick-check.stale`, GH #557), and resets history, the Solution and
everything else as any start does. In every other case (a virtual session, another kind, another `state`) the
flag changes nothing.

`MethodSolveDiscarded(effectId, revision)` records that the result of `Effect.MethodSolve` was dropped as stale
(PO 2026-12-03, GH #508). In an active session it sets `lastDiscarded` to
`EffectResultDiscarded(effectId, revision, current revision)` and changes nothing else, not even the last Move's
feedback or the restore note; idle ignores it. A build cancelled before it completes has no result and records
nothing.

Practice sessions (`PRACTICE`, Story 7.4): `PracticeStarted(lesson, tutorConfig)` starts an
independent practice session for `lesson` at its generated scramble entry state, replacing any active
session. Like `LessonStarted` it resets undo/redo history to the entry state, clears `noticeStep`,
`revealRequested` and the last Move's feedback, cancels pending confirmations, and snaps to the entry
state. An active attempt is closed with `ABANDONED` when replaced or suspended. Practice sessions run with
`assistanceLevel = REDUCED`, capping the Hint Ladder at `TARGET` (2 rungs: `Hint (0/2)`, `Hint (1/2)`,
`Hint (2/2)`). Moves, `Undo`, `Redo`, `Reset`, and `HintRequested` mutate practice sessions like Lessons;
when the Stage completion predicate is satisfied, `AttemptEnded(COMPLETED, REDUCED)` is emitted.

`Reset` with unsaved steps (at least one committed, not-undone Move) only issues
`Effect.ConfirmReset` and records it as `pending`; without unsaved steps it resets at once, which
leaves `virtual` at the entry state and clears redo.

The tutor fields: `LessonStarted` (with the content's `tutorConfig`) keeps `teachingMode` (the last
mode is remembered) and, like an applied `Reset` or `ResetConfirmed`, clears `noticeStep` and sets
`revealRequested` to false; a `Reset` that only asks leaves them until it is confirmed.
`TeachingModeChanged` sets `teachingMode`, `RevealRequested` sets `revealRequested`.

The Hint Ladder (FR-11): `hintRung` is the shown step's rung (`NONE`, `CLUE`, `TARGET`,
`DEMONSTRATION`) and `hintsUsed` the Hints applied in this attempt. `HintRequested` applies only when
`HintLadder.canClimb(teachingMode, shownRung, decision.advance, assistance.top)` holds (with adaptive assistance off, `shownRung` is `hintRung` and the top is `DEMONSTRATION`): not in *Show me*, below
`DEMONSTRATION`, and not while the tutor says `advance` (a Notice or completion is shown); it then
raises `hintRung` by exactly one rung and `hintsUsed` by exactly one, and otherwise changes nothing
(beyond clearing the last Move's feedback). The decision reveals the Moves from `TARGET` up
(`reveal` = *Show me* or `revealRequested` or `hintRung` ≥ `TARGET`); `RevealRequested` (Guide me's
*Show the Move*) is not a Hint and leaves both fields. `hintRung` is per-step state (AD-6): it resets
to `NONE` wherever `revealRequested` resets — `LessonStarted`, `SolvePlaybackStarted`, an applied
`Reset` or `ResetConfirmed`, `StepAdvanced`, and any history change that changes the shown step —
and `TeachingModeChanged` keeps it. `hintsUsed` counts per attempt: `LessonStarted` and
`SolvePlaybackStarted` set it to 0 and no other event lowers it (not a step change, `Undo`, `Reset`
or a mode change); Story 6.3 persists it.

The current step is never stored: `stepIndex` is derived (`Tutor.shownStep`) from the Lesson, the
entry state, the Cube State and `noticeStep`, which only keeps a completed step's Notice on the card
until *Next*. After any history change in a Lesson (`MoveCommitted`, `Undo`, `Redo`), with `s0` the
step shown before and `d1` the current step after (`Tutor.currentStep`), `noticeStep` becomes `s0`
when `d1 > s0` and the Lesson is not satisfied, else none; `revealRequested` resets whenever the
shown step changes. `StepAdvanced` applies only when the tutor's decision says `advance` and the
Lesson is not yet satisfied; it then clears `noticeStep` and hides the Moves again
(`revealRequested` false). None of `TeachingModeChanged`, `RevealRequested`, `HintRequested` and `StepAdvanced`
changes the Cube State, the history or `revision`.

`lastMoveFeedback` and `lastDiagnosis` are `Assess.classify`'s word on the last committed Move,
judged against the step derived from the state before it (`MoveFeedback`: On path, Progress,
Neutral or Harmful, and the `Diagnosis` it names, if any). `MoveCommitted` sets them only while the
Teaching Mode is *Test me*; a `MoveCommitted` in any other mode clears both. The tutor's decision
shows the feedback only in *Test me* (beside the Notice or completion when the Move finished a step
or the Lesson) and the Diagnosis only in *Test me* while the step is not yet done (`advance`). Every
other event in a Lesson session clears both (AD-5): `LessonStarted`, `Undo`, `Redo`, `Reset` (also
when it only asks for confirmation), `ResetConfirmed` and `ResetDeclined` (also when discarded),
`TeachingModeChanged`, `RevealRequested`, `HintRequested`, `UsualHelpRequested`, `StepAdvanced` and `RetryRequested`, and
each of these also returns `guidedRecovery` to `None`; none of these clearings advances
`revision` by itself. The three Guided recovery events (`GuidedRecoveryRequested`, `RecoveryPlanned`,
`RecoveryPlanFailed`) act on the Diagnosis and never clear it. A Diagnosis never replaces or rewinds `virtual`: the Cube State stays
the Learner's own.

The Checkpoint (FR-12): `checkpoint` is the history at the last Objective boundary, `null` in an idle
or Solve Playback session (AD-20) and, in a Lesson, always with nothing to redo. `LessonStarted` and
an applied `Reset` or `ResetConfirmed` set it to the entry history. After any history change in a
Lesson (`MoveCommitted`, `Undo`, `Redo`) whose result has a pending Notice (`noticeStep`) or meets the
Lesson's Completion Predicate (`objectiveMet`), it becomes the new history with redo dropped. Nothing
else writes it: a Move that disturbs preserved pieces, the tutor events and `RetryRequested` leave it,
and an `Undo` below a boundary does not lower it. It never holds the current step (AD-6), and its
changes never advance `revision`.

*Try again* (`RetryRequested`): in a Lesson whose history differs from `checkpoint`, the history
becomes `checkpoint` (the next `revision`, a pending confirmation cancelled), `noticeStep` clears,
`revealRequested` is false and `hintRung` is `NONE`; the Lesson, its entry, `teachingMode`,
`hintsUsed` and `checkpoint` stay, and the net snaps to the Checkpoint's state. It pushes nothing
undoable and leaves nothing to redo, though the restored history can still be undone Move by Move.
When the history already equals `checkpoint` it changes nothing but the last Move's feedback and
Diagnosis, which it clears like every other non-commit Lesson event; idle and playback sessions
ignore it.

Guided recovery (FR-12, Story 4.5): `guidedRecovery` is `None`, `Planning(effect)`, `Planned(moves,
pieces, text)` or `NotFound`, and `None` in an idle state, at `LessonStarted` and `SolvePlaybackStarted`.
The goal (`RecoveryPlanner.goal`) is the preserved pieces at the Checkpoint's state and at the state
before the last Move (`history.undo().state`). `canGuideBack` holds in a Lesson whose shown Diagnosis
offers *Guide me back*, while `guidedRecovery` is `None`, with a Checkpoint and the goal unmet on
`virtual`. `GuidedRecoveryRequested` then issues `Effect.PlanRecovery(nextEffectId, revision, virtual,
goal, recoveryMaxDepth, moves)` and sets `Planning`; `nextEffectId` rises by 1 and `revision` stays.
Otherwise it changes nothing. The plan is searched by the `PlanRecovery` use case off the reducer
(IDA*, 3 s timeout, `Dispatchers.Default`), never in `reduce`.

A result (`RecoveryPlanned`, `RecoveryPlanFailed`) is current when `guidedRecovery` is `Planning` with
the same `effectId` and `revision`, and that `revision` is the current one. A current `RecoveryPlanned`
is verified again: when its Moves take `virtual` to a state meeting the goal it becomes `Planned` (the
plan copy, `RecoveryPlanner.describe`), else `NotFound`; a current `RecoveryPlanFailed` becomes
`NotFound`. A result that is not current changes nothing but `lastDiscarded`
(`EffectResultDiscarded`); when a newer revision overtook it and `canGuideBack` holds, a fresh
`Effect.PlanRecovery` is issued at the current revision and `guidedRecovery` is `Planning` (the
re-offer, as for a stale `ResetConfirmed`).

Every history change (`withHistory`) returns `guidedRecovery` to `None`, which cancels a running plan
(AD-3), with one exception: a `MoveCommitted` or `PhysicalConfirmed(move)` equal to the first Move of a `Planned` plan keeps it
`Planned` with the Moves left, and `None` once none are left. A plan is never applied to the cube; the
Learner turns its Moves.

Adaptive assistance (FR-13, Story 4.6): `LessonStarted(lesson, tutorConfig, at, adaptiveAssistance)`
records the `ADAPTIVE_ASSISTANCE` flag (a `session` field; the app reads the flag, `:core:*` never
does) and resets `stepMistakes` (Harmful Moves per step), `cleanSteps` (steps in a row completed
cleanly), `cleanCredited` (the steps whose clean completion already counted), `stepHelped` (the steps
that used help: an applied `HintRequested` or a `RevealRequested` adds the shown step) and `assistanceDismissed`
(the level dismissed per step); no other event resets them, not
`Reset` and not `RetryRequested`, and idle and playback sessions hold them empty or 0. `MoveCommitted`
assesses the Move with `Assess.classify` in *Test me*, and also in *Guide me* and *Let me try* while
`adaptiveAssistance` is on; only *Test me* keeps `lastMoveFeedback` and `lastDiagnosis`. A Harmful
result adds 1 to `stepMistakes[Tutor.currentStep(before)]` and sets `cleanSteps` to 0. A commit that
makes a Notice newly pending or newly completes the Lesson completes `s0`, the step shown before: it
is clean when `s0` has no mistakes (counted after this Move) and the before-state `hintRung` is
`NONE` with no reveal, and `s0` is not in `stepHelped` (a step that used help is never clean in this
Lesson, even after `Reset` or `RetryRequested`), which raises `cleanSteps` by 1 and adds `s0` to `cleanCredited` — once per Lesson: a clean
completion of a step already in `cleanCredited` (say after an `Undo` across its boundary) leaves
`cleanSteps`; any other completed step sets it to 0. `Undo`, `Redo`,
`Reset` and `RetryRequested` never count.

`assistance` is derived, never stored: `USUAL` outside a Lesson, with the flag off, in *Show me*, or
when the level equals `assistanceDismissed[stepIndex]`; else `AdaptivePolicy.level(tutorConfig.adaptive,
stepMistakes[stepIndex], cleanSteps)` — `GUIDE`, `DEMONSTRATE`, `EXPLAIN` at their mistake thresholds,
`REDUCED` at the clean-step threshold, else `USUAL`. Each level is a floor and a top on the Hint
Ladder: `shownRung` is `hintRung` held within them, the decision reveals from `shownRung`, and
`HintRequested` climbs from `shownRung` (`hintRung = shownRung.next()`) only below the level's top
(`TARGET` when `REDUCED`). `UsualHelpRequested` sets `assistanceDismissed[stepIndex]` to the current
level when it is not `USUAL` and otherwise changes nothing (beyond the generic clear); a later rise to
a different level shows again. No level, and no adaptive event, ever changes `teachingMode`, plays a
Demonstration in `reduce` or applies a Move, and none of these fields advances `revision`. A
`MoveCommitted` or `PhysicalConfirmed(move)` equal to the next Move of a `Planned` Guided recovery is
never a mistake, whatever `Assess.classify` says of it: it adds nothing to `stepMistakes` and does not
set `cleanSteps` to 0 for being Harmful.

The app plays the shown step's Moves once on the net when the step escalates to `DEMONSTRATE` (any
session interaction cancels it) and records its start with `StepDemonstrated(step)`, so an interrupted one is not
replayed. In a Lesson or Practice
session it adds a step of the Lesson to `demonstratedSteps` and changes nothing else: no `revision`,
and the last Move's feedback, the Diagnosis, `guidedRecovery` and `restoreNote` all stay. The field is
snapshotted, so the demonstration is not replayed after the screen or the process is reopened;
`LessonStarted`, `PracticeStarted`, `SolvePlaybackStarted` and an applied `CheckpointRestored` empty it.

`PersistCheckpoint` is appended after Lesson transitions when the Checkpoint changes, on every
`LessonStarted`, on an applied `CheckpointRestored`, and on every accepted `ModeSwitched` in a Lesson (in both
directions, with the new `mode` and the unchanged `checkpoint` history: `ModeSwitched` never moves the recovery boundary). It consumes one effect ID, carrying the
committed revision, content IDs, boundary history, teaching settings and event time. Snapshot
restoration, playback and tutor-only changes never emit it. The host serializes it off the main thread.

`CheckpointRestored` applies only from IDLE for the matching Lesson (or, when that Lesson was
removed, another Lesson of the Checkpoint's Stage, which the host picks as the Stage's first), with
validated Facelets, matching orientation IDs and a parsed history that reaches the stored cube.
Matching content, stage and Lesson resume the boundary history without redo. Otherwise the stored cube becomes the entry with
empty history and `restoreNote = Text("msg.lesson.updated")`. Tutor counters are fresh in both cases. A matching restore sets `restoreNote = Text("msg.lesson.resumed")`,
as does every applied `SessionRestored`. `SessionRestored` applies to `LESSON`, `TWO_LOOK` and `PRACTICE` snapshots
whose Lesson the host resolves (for `PRACTICE`, only the generated LL practice, rebuilt from `SessionSnapshot.practiceEntry`, falling back to `start` for older snapshots),
and takes `twoLookAlgorithms` from the event.
`restoreNote` is transient, null in IDLE and never snapshotted. Every later event taken by a Lesson
clears it except `SnapshotSaveFailed`, `SnapshotLoadFailed`, `CheckpointSaveFailed` and
`CheckpointLoadFailed`, which change nothing.

After a restart, the Tutor's step and path come from the Lesson's authored entry; history and Reset come from the stored cube.

`attemptOpen` and `attemptAssistance` never advance `revision`. `LessonStarted` and an applied
`CheckpointRestored` start an attempt only for an unmet Objective; `SessionRestored` continues the
saved attempt without effects. Reset and *Try again* retain the attempt and its counters.
The peak assistance is raised after every Lesson transition before completion closes the attempt
once. Undo and Redo after completion never reopen it. Replacing an open Lesson emits ABANDONED
with its old counters and peak help.

Attempt effects follow existing effects in order: `AttemptEnded(ABANDONED)`, `PersistCheckpoint`,
`AttemptStarted`, `AttemptEnded(COMPLETED)`. Each consumes one effect ID at the resulting revision
and carries the event time. The host uses the previous session ID for ABANDONED and the current ID
for other rows, saving them atomically with the transition's snapshot.

TeachingModeChanged emits one UpdatePreference(LastTeachingMode) effect only when the mode changes, consuming one effect id. LessonStarted uses its optional mode; restores retain their stored mode.

Physical-mode transitions (Epic 8, AD-3, AD-5):
- The 5-state Sync State Machine (`VIRTUAL`, `PHYSICAL_AWAITING_CONFIRM`, `PHYSICAL_PREDICTED`, `PHYSICAL_VERIFIED`, `PHYSICAL_MISMATCH`) tracks the physical cube's expected state honestly without guessing.
- In physical mode, `virtual` mirrors `expected`.
- `ModeSwitched`, `EditorEntered`, and `CheckpointRestored` act as undo barriers that clear redo and prevent undo from crossing mode boundaries.
- When switching from physical mode to virtual mode (`ModeSwitched(VIRTUAL)`), `virtual := expected`, undo/redo is cleared as an undo barrier, and `restoreNote` is set to `Text("msg.physical.back-to-virtual")`. `reduce` preserves `restoreNote` across the `ModeSwitched` transition.
- When switching to physical mode (`ModeSwitched(PHYSICAL)`), `expected := virtual`, `syncState` becomes `PHYSICAL_AWAITING_CONFIRM`, undo/redo is cleared, and `restoreNote` is cleared.
- Restoring a physical Checkpoint (`CheckpointRestored`) or physical snapshot (`SessionRestored`) after a kill or suspended session lands in `PHYSICAL_AWAITING_CONFIRM` with `observed` cleared, `expected` and `virtual` set to the stored/history cube state, and no effects resumed, displaying the Confirm-your-cube card.
- `Effect.PersistCheckpoint`, `Checkpoint.of`, and `SessionSnapshot` record the session mode (`CubeMode.PHYSICAL` or `CubeMode.VIRTUAL`).
- `Undo` in physical mode reverts `expected` (and `virtual`), transitions `PHYSICAL_MISMATCH` back to `PHYSICAL_PREDICTED`, and emits `Presentation.Instruct` with the inverse move and text `"Turn {move} on your cube to undo."`. At an undo barrier, `Undo` is a no-op.
- `Redo` in physical mode is a no-op: the app cannot redo a turn on the Learner's cube, so `reduce` returns the same state.
- `PhysicalConfirmed(null)` in `PHYSICAL_AWAITING_CONFIRM` confirms that the physical cube matches the expected state, transitioning to `PHYSICAL_PREDICTED` without changing revision.
- `PhysicalConfirmed(null)` in `PHYSICAL_MISMATCH` is *It matches after all*: it returns to `PHYSICAL_PREDICTED` with `observed` cleared and `expected` and revision unchanged.
- `PhysicalConfirmed(move)` in `PHYSICAL_PREDICTED`, `PHYSICAL_VERIFIED` or `PHYSICAL_MISMATCH` is one commit: `expected := expected.apply(move)` (rung 1 may replace the last confirmed Move, below), `virtual` follows, `history` pushes the Move (undoable), `observed := null`, `syncState` becomes `PHYSICAL_PREDICTED`, revision advances, and the Notice, Checkpoint boundary and adaptive count rules of a `MoveCommitted` apply, with `Presentation.Animate`.
- `PhysicalConfirmed(move)` in `PHYSICAL_MISMATCH` (rung 1 of the mismatch ladder) with a confirmed Move to take back (`history.canUndo`, so within the undo barrier) **replaces** it: `history := history.undo().commit(move)` (one entry, nothing left to redo), `expected := ` the state before that Move`.apply(move)`, and the Objective, Notice, Checkpoint boundary and adaptive rules run from that earlier state. A Checkpoint holding the replaced Move follows the replacement. The net cannot animate one turn from the replaced Move, so the presentation is `Presentation.Snap`. With nothing to take back (an undo barrier, or straight after `PHYSICAL_AWAITING_CONFIRM`) the Move goes on top of `expected`, with `Presentation.Animate`. In every Teaching Mode `lastDiagnosis` is `Assess.diagnosePhysicalMove` with that base (null for a Move on the authored path), at most `LIKELY` (`Diagnosis.predicted`), and `lastMoveFeedback` stays null.
- Physical Certainty (`Assess.decide`) is `lastDiagnosis.certainty` whenever a Diagnosis exists, also while `advance` hides it on the card, so a commit that meets the Objective is never a false `VERIFIED`; without one, `PHYSICAL_MISMATCH` is `UNKNOWN` and any other unobserved physical state (`PHYSICAL_AWAITING_CONFIRM`, `PHYSICAL_PREDICTED`) is `LIKELY`, never `VERIFIED` (AD-5). `PHYSICAL_VERIFIED` holds a Full observation, so its Certainty is that observation's, and a Diagnosis there only explains. A `PhysicalConfirmed(move)` leaves a predicted cube, so a Diagnosis it sets in *Test me* is at most `LIKELY`.
- `PhysicalConfirmed` of either kind keeps `lastMoveFeedback`, `lastDiagnosis` and `guidedRecovery` from the generic clearing: `PhysicalConfirmed(null)` never clears them, and a commit sets the first two for itself. A commit follows a `Planned` Guided recovery by the virtual rule (the plan's next Move keeps the plan with the Moves left; none left: `None`; any other Move ends it).
- A `PhysicalConfirmed(move)` outside `PHYSICAL_MISMATCH` with no Diagnosis of its own keeps a `lastDiagnosis` for which `canGuideBack` held, so an offered Guided recovery survives the physical confirms that follow; `canGuideBack` must still hold after the commit, so a confirm that meets the goal drops it. Carried past a confirm its Certainty is at most `LIKELY` and it names no candidates (`Diagnosis.carried`), never a false `VERIFIED` on a predicted cube.
- Rung 2 of the mismatch ladder is presentation-only: every answer leads to rung 3, the session does not change and `observed` stays null. No `Partial` observation is produced in v1.0.
- `MismatchReported` transitions from `PHYSICAL_PREDICTED` or `PHYSICAL_VERIFIED` to `PHYSICAL_MISMATCH`, keeping `expected`, `virtual`, and revision unchanged.
- `EditorEntered(state)` in physical mode (`PHYSICAL_AWAITING_CONFIRM`, `PHYSICAL_PREDICTED`, `PHYSICAL_VERIFIED` or `PHYSICAL_MISMATCH`) accepts a validated cube state, transitioning to `PHYSICAL_VERIFIED`, setting `expected := state`, `virtual := state`, `observed := PhysicalObservation.Full(state)`, resetting history as an undo barrier, offering Guided recovery, and advancing revision. `lastDiagnosis` is what `Assess.diagnose` finds, null when it finds nothing. In `VIRTUAL` it is ignored. The next `PhysicalConfirmed(move)` returns to `PHYSICAL_PREDICTED` with `observed` cleared.
- `expected` changes ONLY upon `PhysicalConfirmed` with a move, `Undo` of a `PhysicalConfirmed`, or an accepted Full observation (`EditorEntered`).
- `PhysicalSolveConfirmed` is accepted only in a Lesson or Practice session, in `PHYSICAL_PREDICTED` or `PHYSICAL_VERIFIED`, with `objectiveMet` and not yet confirmed; otherwise `reduce` returns the same state. It sets `physicalSolveConfirmed` and clears `physicalSolveUnconfirmed`, and never changes `revision`, history, `expected` or `checkpoint`.
- Flag rule after every Lesson or Practice transition that changes the state: an unmet Objective clears both flags; an accepted `PhysicalSolveConfirmed` sets confirmed and clears unconfirmed; a physical session with the Objective met and not confirmed is unconfirmed; otherwise both stay, so a switch to virtual mode keeps an unconfirmed solve unconfirmed. `LessonStarted` and `PracticeStarted` start both false, then the rule applies. `SessionRestored` takes both from the snapshot. `PersistCheckpoint` and `Checkpoint` carry `physicalSolveUnconfirmed` (absent in older payloads: false), and `CheckpointRestored` copies it before the rule applies, so resuming from a Checkpoint cannot skip the confirmation; `physicalSolveConfirmed` is not carried.
- `SessionHost` writes a physical session's completion only on an accepted `PhysicalSolveConfirmed`; a virtual session writes when `objectiveMet` flips.

2-look Lessons start through `LessonStarted(kind = TWO_LOOK)` and use the taught-session Move, Teaching Mode, Hint, attempt and recovery transitions. They resume through snapshots. Checkpoints remain restricted to `LESSON`.

LL practice passes the content-derived 2-look Algorithm Move lists in `PracticeStarted.twoLookAlgorithms`. The reducer keeps them only for that practice; other session starts clear them. `AttemptEnded.errors` is `SessionState.twoLookErrors` when the set is non-empty: `TwoLookSolve.offPathMoves(history, pathEntry, twoLookAlgorithms)`, the off-path count over `history.done` plus one when the history no longer starts at the practice entry (a mode switch or the Manual Cube Editor replaced it, so earlier Moves are no longer evidence). It remains the step mistake count for Course practice. A physical LL practice keeps its attempt open while the Objective is met and unconfirmed: `AttemptEnded(COMPLETED)` is emitted only by the accepted `PhysicalSolveConfirmed`. A physical `SessionRestored` of an LL practice keeps the committed Moves (redo cleared) as 2-look evidence instead of acting as an undo barrier, and still lands in `PHYSICAL_AWAITING_CONFIRM`. `SessionSnapshot.practiceEntry` stores the generated scramble (`pathEntry`) only for `PRACTICE` with non-empty `twoLookAlgorithms`; restore rebuilds the LL practice from it, falling back to `start` for older snapshots.

## Quick Check (Story 10.6, AD-3/AD-5)

QuickCheckRequested issues a revisioned capture only in a configured physical Lesson or Practice
(predicted, verified or mismatch). Results compare observed home-frame colors against one configured
candidate enumerator. Unique, covered evidence verifies a Full observation or a Partial match with
the empty candidate. A Partial mismatch remains LIKELY and keeps its candidates; only a Full
observation can verify a mismatch. A consistent observation excluding Expected
sets mismatch. Inconsistent Partials preserve Sync State and observation. No result changes Expected,
history or revision, and no Partial is completed or adopted. Full verified matches reset touched layers;
Partial verification keeps them. Physical commits and Undo accumulate touched layers; Editor resets them,
and other Expected changes or virtual/awaiting-confirm states invalidate the Full-evidence baseline.
Stale results record lastDiscarded and clear their pending request, offering msg.quick-check.stale only
for Learner-started checks. Unknown ids preserve the pending request. Cancellation clears its matching
request and retry text; a cancellation of any other capture changes nothing. Leaving physical mode (virtual or
awaiting confirmation, including every session start) clears the pending capture, the retry text and the
latest result, and any change of Expected clears the latest result. These events do not keep Move feedback,
Diagnosis or Guided recovery.

Story 10.7: Quick Check also applies in physical Solution Playback when started with tutor configuration.
Full requests capture all six faces. Empty Partials clear pending and record an UNKNOWN result with no
candidates (Story 10.29) that replaces the previous Quick Check result, so a later mismatch decision
reads UNKNOWN; Sync State and observed evidence stay unchanged; Editor entry cancels pending,
so a late result is discarded without a retry. Mismatch decisions use Quick Check certainty.
AdoptObserved requires a Full mismatch in a moves-taking session; it replaces Expected and virtual,
resets history and coverage, retains the previous Checkpoint and diagnoses against it, then plans
Guided recovery when available. Playback never adopts, and Done in mismatch commits on top.
A VERIFIED match at an unconfirmed physical Objective also confirms the solve.
Device-fix round 1 (PO 2026-11-17): `SolvePlaybackStarted(fromAcceptedScan = true)` (a start from a scan the Learner
accepted, unchanged or corrected in the Editor (round 2), or from a Full Quick Check observation) sets `observed` Full(start) and `touchedSinceVerified` = {}; that
baseline survives the virtual playback start and the first switch to physical, so the first Quick Check plans only
the faces the confirmed Moves touched. A switch back to virtual drops it, and any other start keeps no baseline.
In physical playback a Full mismatch sets `canResolveObserved` (the app re-solves the observed cube and restarts
playback from it); a Partial mismatch offers the full scan as in a Lesson.
An Unknown result (unreadable, or readable and explained by no candidate) applied while the Sync State is already
mismatch sets `unknownAfterMismatch` (PO 2026-12-03, GH #508): while that result is held, `canAdoptObserved` and
`canResolveObserved` are false, so `AdoptObserved` is ignored and a re-solve in flight is dropped. The next applied
result sets it anew, and it ends with the result. The check that first creates a mismatch does not follow one.
*Scan all 6 faces* and playback *Undo* keep their own rules.
