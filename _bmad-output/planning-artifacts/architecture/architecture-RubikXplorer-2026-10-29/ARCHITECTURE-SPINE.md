---
name: 'RubikXplorer'
type: architecture-spine
purpose: build-substrate
altitude: feature
paradigm: 'hexagonal (ports & adapters) + functional core / imperative shell'
scope: 'RubikXplorer Android app MVP — whole system (FR-1..FR-28, NFR-1..NFR-13); FR-21..FR-28 in progress for v1.0, flag-gated (SCP 2026-11-14; v1.1 retired by SCP 2026-11-25 retire-v1-1); FR-29 (P1) deferred; FR-30 method-aware solutions and FR-21..FR-27 move into v1.0 (SCP 2026-11-20)'
status: final
created: '2026-10-29'
updated: 2026-12-05
binds: [FR-1, FR-2, FR-3, FR-4, FR-5, FR-6, FR-7, FR-8, FR-9, FR-10, FR-11, FR-12, FR-13, FR-14, FR-15, FR-16, FR-17, FR-18, FR-19, FR-20, FR-21, FR-22, FR-23, FR-24, FR-25, FR-26, FR-27, FR-28, FR-30, NFR-1, NFR-2, NFR-3, NFR-4, NFR-5, NFR-6, NFR-7, NFR-8, NFR-9, NFR-10, NFR-11, NFR-12, NFR-13]
sources:
  - _bmad-output/planning-artifacts/prds/prd-RubikXplorer-2026-10-29/prd.md
  - _bmad-output/planning-artifacts/prds/prd-RubikXplorer-2026-10-29/addendum.md
companions: []
---

# Architecture Spine — RubikXplorer

## Design Paradigm

**Hexagonal (ports & adapters)** with a **functional core / imperative shell**:
- The domain is pure, immutable value transformations.
- The application layer owns the session state and declares the ports.
- Adapters do all I/O.
- Gradle module boundaries enforce the dependency direction.

| Layer | Module | Holds | Android deps |
| --- | --- | --- | --- |
| Domain (functional core) | `:core:domain` | cube model, Notation, `CubeValidator`, content model, predicates, tutor rules (`Assess`, `CandidateEnumerator`), `LastLayerMatcher`, recognition classification and assembly, `PlaybackController`, `MoveNote`, `StickerAppearance` | none |
| Solver adapter | `:core:solver` | clean-room Kotlin Kociemba two-phase implementation of `CubeSolver` | none |
| Application | `:core:application` | use cases, ports, `LearningSession` reducer, transition table | none |
| Shell | `:app` | Compose UI, ViewModels, `SessionHost`, Hilt, adapters (renderer, gesture interpreter host, Room, feature flags); CameraX only in the build-time camera source set `app/src/camera/` (AD-9) | yes |

```mermaid
graph TD
  app[":app — UI · ViewModels · SessionHost · Hilt<br/>adapters: renderer · camera · Room · flags"]
  application[":core:application — use cases · ports · reducer"]
  solver[":core:solver — CubeSolver (own Kociemba)"]
  domain[":core:domain — cube · notation · content · tutor · recognition · playback"]
  app --> application
  app --> solver
  app --> domain
  application --> domain
  solver --> application
  solver --> domain
```

## Invariants & Rules

### AD-1 — Module dependency direction [ADOPTED]

- **Binds:** all
- **Prevents:** Android or framework types leaking into business logic; adapters calling each other sideways.
- **Rule:**
  - Dependencies follow the diagram above and nothing else.
  - `:core:*` are `kotlin("jvm")` modules with no Android, Compose, Room, CameraX or Hilt dependency.
  - `:core:application` declares every port.
  - Adapters live in `:app` or (for `CubeSolver`) `:core:solver`. Only `:app` wires them.

### AD-2 — Cube State: cubies + orientation, one home frame, one sticker layout

- **Binds:** FR-1, FR-2, FR-10, FR-14, FR-15, FR-18, FR-21–FR-28, NFR-4
- **Prevents:** renderer, editor, scanner, predicates and Solver disagreeing on piece identity, held orientation or sticker indexing.
- **Rule:**
  - **State:** `CubeState = (cubies, orientation)`.
    - `cubies` holds corner and edge permutation and orientation, relative to the centers.
    - `orientation` is one of the 24 whole-cube rotations. It maps the Learner-facing faces U R F D L B to center colors.
  - **Moves:**
    - A face Move is applied *through* `orientation`.
    - A Cube Rotation (x, y, z) changes only `orientation`.
    - Slice and wide Moves are applied as their face-turn equivalent plus a rotation.
  - **Equality and solved status:**
    - `isSolved` and every predicate ignore `orientation`.
    - Sync comparison checks `cubies` and `orientation` separately. A difference in orientation alone is the Error Category `UNEXPECTED_ORIENTATION`.
  - **Home frame:** in the solved home state, WHITE is on U and GREEN is on F (so RED is on R). Content entry states, Scrambles and fixtures are expressed from home.
  - **`Facelets`:** a `List<Color>` of 54 entries in URFDLB face order. Within each face, indices 1–9 run row-major as in the Kociemba net:
    - U: B edge at the top.
    - D: F edge at the top.
    - F, R, B, L: U edge at the top.

    A diagram fixture of this layout is checked in.
  - **Validation gate:** `CubeValidator.validate(Facelets): ValidationResult` in `:core:domain` is the only route from `Facelets` to a `CubeState`.

### AD-3 — One state owner per flow: `LearningSession`, revisioned

- **Binds:** FR-1–FR-13, FR-16, FR-17, FR-19, FR-20, FR-26, FR-27, NFR-1, NFR-4, NFR-6
- **Prevents:** drift between engine, rendering and Expected State; two event loops over one flow; stale async results applied to a newer state.
- **Rule:**
  - **Sessions:**
    - Every `LearningSession` has a `SessionKind`: `LESSON`, `PRACTICE`, `TWO_LOOK` or `SOLVE_PLAYBACK`.
    - At most one session is active app-wide. It is held by an `@Singleton SessionHost` in `:app`, never by a ViewModel.
    - Starting a session of another kind first suspends the current one.
  - **Not sessions (AD-20):** the Library, Demonstrations, the free cube, the Manual Cube Editor and Scan review.
  - **Algorithm practice on a real cube (SCP 2026-11-20, #208):** Algorithm detail stays outside any session. Its *I'm doing it on my cube* starts a `SOLVE_PLAYBACK` session whose Move list is the Algorithm's set-up Moves (inverse from solved, skippable) followed by the Algorithm, so *Done*, the Expected State, the mismatch ladder and Quick Check work exactly as in Solution Playback. No new `SessionKind`; like every `SOLVE_PLAYBACK`, it is not resumed after the app closes.
  - **Reducer:**
    - Every change is a `SessionEvent`, applied by the pure `reduce(SessionState, SessionEvent): Transition(state, effects, presentation)`.
    - Events are serialized on one confined loop. Each event is stamped with `at: Instant` at dispatch, and the reducer never reads `Clock` or `RandomSource`.
    - `reduce()` does only bounded work: predicates, rule tables, and candidate enumeration up to the configured `maxDepth`. Any search (Solver, `RecoveryPlanner`) runs as an Effect with a timeout.
  - **Revisions:**
    - `SessionState.revision` increases monotonically.
    - Every async Effect carries an `effectId` and the `revision` it was issued at, and its result event echoes both.
    - The reducer applies a result only when its `revision` is current. Otherwise it records `EffectResultDiscarded` and re-offers the action if the user started it.
    - Any event that changes `virtual` or `expected` cancels the effects that depend on them.
  - **Transitions:** the normative transition table (`session/TRANSITIONS.md`) and the Sync State Machine below define, for each event and mode:
    - which of `virtual`, `expected` and `observed` the event mutates;
    - whether it can be undone;
    - whether it clears redo.

    The minimum rules are:
    - In physical mode, `virtual` mirrors `expected`.
    - Undoing a `PhysicalConfirmed` reverts `expected` and asks the Learner to perform the inverse.
    - `ScanAccepted`, `ModeSwitched` and `CheckpointRestored` are undo barriers and clear redo.
    - Any `PhysicalConfirmed` marks a prior `observed` as stale.
  - **Teaching Mode:** `teachingMode` is a field of `SessionState`. Predicate evaluation never depends on it. When to reveal the next Move is decided by `TutorDecision.reveal`, never by a screen.

```mermaid
stateDiagram-v2
  [*] --> Virtual
  Virtual --> PhysicalAwaitingConfirm: ModeSwitched(physical)
  PhysicalAwaitingConfirm --> PhysicalPredicted: PhysicalConfirmed(match) / ScanAccepted(Full) / EditorEntered
  PhysicalPredicted --> PhysicalPredicted: PhysicalConfirmed(move) [observed→stale]
  PhysicalPredicted --> PhysicalVerified: ScanAccepted(matches expected) [Assess = VERIFIED]
  PhysicalVerified --> PhysicalPredicted: PhysicalConfirmed(move)
  PhysicalPredicted --> PhysicalMismatch: MismatchReported / ScanAccepted(differs)
  PhysicalVerified --> PhysicalMismatch: MismatchReported
  PhysicalMismatch --> PhysicalPredicted: Undo / GuidedRecovery / AdoptObserved(Full)
  PhysicalPredicted --> Virtual: ModeSwitched(virtual) [virtual := expected]
  PhysicalVerified --> Virtual: ModeSwitched(virtual)
  Virtual --> Virtual: MoveCommitted / Undo / Redo
  note right of PhysicalAwaitingConfirm: CheckpointRestored in physical mode always lands here
```

### AD-4 — Commit before animate; the renderer is a projection

- **Binds:** FR-1, FR-2, FR-3, FR-6, FR-16, FR-18, NFR-1, NFR-2, NFR-4, NFR-7
- **Prevents:** half-applied Moves; the rendered cube differing from logical state; buttons and gestures taking different paths.
- **Rule:**
  - **Commit first:** every input source (gesture, button, accessibility action) produces a `MoveIntent`. The ViewModel maps every `MoveIntent` to the same `MoveCommitted` event: a `SessionEvent` in a Learning Session, or a `FreeCubeEvent` reduced by the pure free-cube reducer on the free cube, which stays outside the session model (AD-3, AD-20). Input during an animation is committed immediately.
  - **Presentation:** each `Transition.presentation` is a list of `Animate(move)` or `Snap` items, each carrying its target `revision` and `CubeState`.
    - Undo produces `Animate(inverse)`.
    - Restores and scans produce `Snap`.
    - When more than 3 items are queued, the queue fast-forwards at increased speed. It never drops a committed Move.
  - **Renderer contract:** `CubeRenderer` receives a `CubeState`, the presentation queue and a `RenderStyle` (color-blind display, speed). It never mutates state.
  - **Test hook:** the renderer exposes `renderedFacelets()` for tests, and must end exactly at the last target state.
  - **Gestures:** gesture interpretation is a pure `GestureInterpreter` (one or two touch paths + view pose → DragPreview? while dragging, MoveIntent? on release). It reads whole paths and locks the axis and layer once the drag passes the lock distance; once locked it reports Active(move, degrees ∈ [−90°, +90°]) or CancelZone, never null. Below the confidence threshold it returns nothing. Touch handling lives in a gesture host separate from the renderer.
  - **View Rotation:** stays local to the renderer and never becomes a `SessionEvent`.
  - **Drag preview:** like View Rotation, the ghost turn of a dragged layer is renderer-local. It never becomes a `SessionEvent` and never changes `renderedFacelets()`, which always returns committed state. Its highlight is a separate per-cubie flag OR-ed with `NetEmphasis`.
    - **Start:** a drag that starts while the queue is busy first runs `PresentationQueue.finishAll()` (every outstanding item applied in order, none dropped, trace sections closed), so the preview always starts from the committed state.
    - **Commit handoff:** on release the renderer holds the ghost at its angle. When the matching `Animate(move)` reaches the queue, `CubieModel.begin` adopts the held turn and continues from its angle over the remaining duration (`1 − |degrees| / 90` of a turn) instead of starting from 0°. If a different item arrives first, or no commit follows (input blocked), the held ghost snaps back to 0° before that item starts.
    - **Cancel:** the layer snaps back with no event (SCP 2026-11-18).
  - **First adapter:** a 2D net renderer is the first `CubeRenderer` (P0.1). The 3D adapter replaces it behind the same port, except on Solution Playback, where both adapters stay and the Learner picks one. The playback view is a preference (written by `UpdatePreference`), never a `SessionEvent`; switching views builds the other adapter at the committed state (`Snap`) with the same playback position, and nothing in the session changes (SCP 2026-11-17 playback view and move glyphs).

### AD-5 — Observations and Certainty

- **Binds:** FR-7–FR-12, FR-16, FR-26, FR-28, PRD Principle 3
- **Prevents:** a predicted cube treated as observed; partial scans "completed" from the Expected State; different screens reporting different Certainty for the same evidence.
- **Rule:**
  - **Fields:** `SessionState` holds `virtual`, `expected` and `observed: PhysicalObservation?`.
  - **Observation types:** `PhysicalObservation` is one of:
    - `Full(state)`, which can be produced only through `CubeValidator`;
    - `Partial(faces: Map<Face, List<Color>>, pose)`, which is checked for internal consistency only, is never completed from `expected` and never becomes a `CubeState`.

    A `Partial` can be adopted (`AdoptObserved`) only after it is completed to `Full` by a Guided 6-face Scan or the Manual Cube Editor.
  - **Who produces Certainty:** only `tutor/Assess` in `:core:domain`, for both confirmations and Diagnoses.
    - It uses one `CandidateEnumerator(expected, maxDepth, moveSet)`, with `maxDepth` and `moveSet` taken from tutor configuration data.
    - `VERIFIED` requires both of:
      - the observed faces cover every face that any Move since the last `Full` VERIFIED observation could have touched;
      - exactly one candidate is consistent;
      - for a `Partial`, that candidate is the empty sequence `[]` (a match). A `Partial` verifies only `[]`; only a `Full` observation verifies a mismatch. A `Partial` mismatch with one consistent candidate is at most `LIKELY`. It still moves Sync State to `PHYSICAL_MISMATCH`, keeps that candidate as the leading hypothesis and offers a Guided 6-face Scan *(SCP 2026-11-17)*.
    - Otherwise the result is `LIKELY` or `UNKNOWN`.
    - `Diagnosis.verified(...)` is a smart constructor that requires a unique match.
  - **Categorical only:** `Certainty` is `{VERIFIED, LIKELY, UNKNOWN}` and `StickerConfidence` is `{CONFIDENT, UNCERTAIN}`. No numeric confidence crosses a module boundary.
  - **Error Categories:** `ErrorCategory` is a closed enum: `WRONG_MOVE_OR_DIRECTION`, `WRONG_PIECE`, `WRONG_PIECE_ORIENTATION`, `UNEXPECTED_ORIENTATION`, `COMPLETED_LAYER_DISTURBED`, `INVALID_ENTERED_STATE`, `UNKNOWN_DISCREPANCY`.
    - Every category maps to exactly one Recovery Path.
    - `when` over it must be exhaustive.
    - There is one test per category.
  - **TutorDecision:** has exactly these fields: `objectiveId`, `satisfied`, `diagnosis?`, `certainty`, `nextAction`, `explanation: Text`, `recovery: Pending(effectId) | Ready(moves) | Unavailable`, `reveal`, `advance`, `feedback: MoveFeedback?`.
  - **Test me feedback:** `MoveFeedback` is a closed enum, `ON_PATH | PROGRESS | NEUTRAL | HARMFUL`. Only `Assess.classify(lesson, entry, before, move, after)` produces it.
    - **When:** it is computed only on `MoveCommitted` in *Test me*, and every other event clears it.
    - **Against what:** it judges the Move against the step derived from `before` (AD-6), never against whole-Objective progress. It checks the outcomes in this order:
      - `ON_PATH`: `before` is an authored path state and `move` is the next authored Move, compared as canonical Moves (AD-7). Either quarter turn of an authored half turn in its direction also counts. This is a state match, never a stored move counter.
      - `HARMFUL`: the Move disturbs a piece the step preserves. It produces a Diagnosis.
      - `PROGRESS`: the step's effective `done` progress rises.
      - `NEUTRAL`: any other case, including a progress drop that disturbs no preserved piece.
    - **On path wins:** while the state is on the authored path, Assess emits no disturbance Diagnosis (`COMPLETED_LAYER_DISTURBED`). This covers the taught Moves that lift a solved piece for a moment.
    - **Physical mode:** a Harmful Diagnosis is `VERIFIED` only on the virtual cube or after a verified observation; on a predicted state it is at most `LIKELY`. While awaiting confirmation or after a mismatch, there is no feedback.
  - **Information-request order** (FR-9): Quick Check → which Move → one face → full re-entry.

### AD-6 — Content is data: schema, predicates, IDs, text

- **Binds:** FR-4–FR-6, FR-12, FR-13, FR-17, FR-18, FR-20, FR-27, NFR-10
- **Prevents:** Lesson logic forked into screens; incompatible content shapes; predicates anchored to the wrong face; key collisions; duplicated Algorithms.
- **Rule:**
  - **Storage:** Stages, Lessons, Algorithms, tutor configuration and Mastery Conditions are JSON under `:core:domain` resources, parsed by kotlinx.serialization.
    - `content/schema/*.schema.json` is the single shape source, and a test checks it against the Kotlin model.
    - Every bundle carries a `schemaVersion` and a `contentRevision` (a hash of the bundle).
  - **Lesson shape:** `{ id, stageId, prerequisites[], objective: TextKey, entryState, demonstration: MoveSeq, learnerAction, completion: Predicate, preserve: Predicate, recovery: RecoveryRef, steps[]: { goal, done: Predicate, preserve, watch, notice: TextKey, moves } }`. Every field is required.
  - **Steps:**
    - **Effective done:** a step's effective `done` is `allOf(lesson.preserve, done)`. The last step's `done` equals `completion`, and the content test checks that they are structurally equal. So when every `done` holds, the Lesson is complete; only `completion` decides that.
    - **Current step:** it is a pure function `Tutor.currentStep(lesson, entry, state)`. It is never stored in `SessionState`, a Checkpoint or a Snapshot.
      - On the authored path (an exact `CubeState` match with a path state), it is the step whose Moves lead to the next path state. After the final Move it is the last step.
      - Off the path, it is the first step whose effective `done` is unmet.
      - So steps done out of order and Undo across a step boundary re-derive it. Per-step UI state (`revealRequested`) resets whenever the derived step changes.
      - In *Show me*, the step card follows the Demonstration's playback position (AD-20).
    - **Preserved pieces:** a step's preserved pieces are derived, never authored. They are the `preservedPieces` of the Lesson's `preserve`, plus those of every other step whose effective `done` holds before the Move. `steps[].preserve` is the Keep card text only.
    - **Content test:** along the authored path, step k's `done` is false at every state before step k's last Move. It holds at the end of step k and at every later step boundary; it may lapse mid-step, as when F' in step 4 of `lesson-03-04` lifts step 1's corner. A step `done` that the registry cannot express uses `state-reached` or a new color-anchored predicate added in Story 4.1.
  - **Predicates:**
    - `Predicate` is a `@Serializable` sealed hierarchy with discriminator `"predicate"` and flat parameters. The registry provides the only combinators, `allOf` and `anyOf`.
    - Predicates are **color-anchored** (they find faces by center color) and orientation-invariant.
    - Each predicate implements `preservedPieces(state)`. `RecoveryPlanner` and `COMPLETED_LAYER_DISTURBED` use it.
    - Each predicate implements a pure `ObjectiveProgress` measure, shared by *Test me*, Diagnosis and recovery.
    - An unknown predicate fails the content test.
  - **IDs:**
    - Stage, Lesson, Case (`case-oll-45`) and Algorithm (`alg-oll-45-a`, which declares its `caseId`) IDs are distinct, stable namespaces. An ID is never reused once shipped.
    - 2-look Lessons reference Algorithm IDs and never copy Notation.
  - **Text:**
    - All Learner-facing text, including domain messages (`msg.*`), is a `Text(key, args)`. The key has the form `<area>.<contentId>.<field>[.<n>]` and uses ICU named arguments.
    - The text lives in `content/strings/<locale>.json`. `strings.xml` holds static navigation chrome only.
    - The content test fails on duplicate, missing or argument-mismatched keys.
  - **Derived data:** Case states and recognition diagrams are derived (AD-19), never stored.

### AD-7 — Notation: one parser, canonical Moves

- **Binds:** FR-1, FR-5, FR-6, FR-16, FR-18, FR-26
- **Prevents:** modules parsing or comparing `R2'`, `r` and `M` differently.
- **Rule:**
  - `Notation.parse` and `Notation.format` in `:core:domain` are the only conversions between strings and Moves. Modules exchange `Move` values.
  - Move equality is by effect (`R2 == R2'`). `format` emits the canonical form.
  - Slice directions follow WCA: `M` turns like `L`, `E` like `D`, `S` like `F`.

### AD-8 — The Solver finds paths; it never teaches

- **Binds:** FR-12, FR-15, FR-16, FR-25, NFR-3, NFR-11
- **Prevents:** tutor behavior depending on Kociemba output; licence contamination; the Solver blocking UI or Lessons.
- **Rule:**
  - **Implementation:** `CubeSolver` is a **clean-room Kotlin implementation** of Kociemba's two-phase algorithm, written from the published description. No third-party solver code is copied.
  - **Callers:** only the `SolveCube` use case calls it, always as an Effect with a timeout of 3 s, or 5 s in debuggable builds (release and benchmark builds keep 3 s; the value is chosen once per process in `:app`, and the Solver's own search cap is unchanged). `PlanRecovery` (`RecoveryPlanner`) and `SolveByMethod` (`MethodSolve`, AD-21) never call it, but use the same Effect-with-timeout shape and the same deadline. *(SCP 2026-11-27 solver-deadline-tier)*
    - Diagnosis, predicates and Placement never call it.
    - It receives `cubies` only and returns Moves relative to the centers. `SolveCube` maps them back through `orientation`.
  - **Results:** returns `SolveResult.{Solved, Invalid, TimedOut, Failed}`. Every `Solved` result is re-verified by applying it to its input before it is shown.
  - **Pruning tables:** built off the main thread and cached in app-private storage. Lessons never wait on them.

### AD-9 — Recognition: neutral samples in, validated observations out

- **Binds:** FR-21–FR-28, NFR-5, NFR-8, NFR-11, NFR-12
- **Status:** v1.0, flag-gated, active from Story 10.9; every camera story binds it (SCP 2026-11-14). **SCP 2026-11-20:** the scan, review, Quick Check, Quick Scan and Placement move into v1.0; Story 10.11 raises their flags for the v1.0 release, so its release build carries the camera source set and the `CAMERA` permission (AD-13 checks and `docs/privacy-facts.json` follow from the manifest). *(SCP 2026-11-25 retire-v1-1: v1.1 is retired; v1.0 scope.)*
- **Prevents:** pixel code spreading across features; camera types reaching the domain; unvalidated or partial scans reaching the Solver; two owners of Color Calibration.
- **Rule:**
  - **Camera adapter:**
    - Only the CameraX adapter touches pixels. It lives in the build-time camera source set `app/src/camera/` (AD-18), never in `app/src/main`.
    - `:app` main code reaches the camera only through the `ScanLauncher` port, with an optional Hilt binding (`@BindsOptionalOf`) that only the camera source set provides. With no binding, every scan entry point is hidden; a debuggable app with a camera flag above OFF and no binding fails at startup.
    - It emits `FaceSample`s: `centerColor`, `upNeighborColor` (only when the prompt named a top, SCP 2026-11-16) and 9 CIELAB samples **in viewfinder order**, plus quality flags and the capture pose.
    - Quick Scan's pixel detection and cell sampling live inside the adapter (`app/src/camera/continuous/`); only neutral 2D sticker-center coordinates, per-cell sampled RGB/CIELAB statistics, and sharpness/glare quality scalars cross into `:core:domain` (never raw frames or Android types).
    - Camera metering and the optional torch stay camera-adapter concerns in `app/src/camera/`; the torch needs no permission and is shown only when the back camera reports a flash unit.
    - **Detection method & reader of record** *(amended SCP 2026-11-24 continuous-quick-scan, Stories 10.30–10.33; supersedes 2-corner Quick Scan escalation of SCP 2026-11-20)*:
      - **Guided 6-face Scan** stays pure Kotlin (`FaceLocator` + `StickerClassifier` + `ScanAssembler` in `:core:domain`), unchanged.
      - **Quick Scan (continuous facelet scan):** uses Cubentia's clean-room LiteRT v2 INT8 sticker-center heatmap model (`sticker_centers_v2_int8.tflite`, `378,288 B` / `369.4 KB`, `UINT8[1,256,256,3] → FLOAT32[1,64,64,3]`, XNNPACK CPU **2 threads**, off-main `analyzerExecutor`) inside **`app/src/camera/continuous/`** behind an optional `@BindsOptionalOf` `StickerCenterDetector` seam. All `org.tensorflow.lite.Interpreter` calls live inside `app/src/camera/` so shipped R8 keep rules hold. Its pure-JVM reader of record in `:core:domain` is **`FaceLatticeFitter` + `ContinuousFaceletMapper`** (intrinsics-free 2D shared-edge face graph, 24-SO(3) regrip merger with symmetry + historical center-color lock + outlier guards, bounded log-RGB AWB drift, shading-invariant CIELAB + WHITE-referenced hue distance + exact 8-per-color balanced refinement, immediate local cubie invariants with evidence-weighted conflict reopening, and per-fragment mid-scan layer-twist detection). Apply the same sticker confirmation decision to the live net and every partial handoff. Withhold or reopen uncertain stickers before publishing observations from different times that cannot be reconciled into one supported scan. *(SCP 2026-12-06 quick-scan-free-order-back-end, Stories 10.39–10.42, PO decisions 2026-12-06)* The reader of record becomes **`FaceLatticeFitter` + `FreeFaceScan`** (`recognition/freeface/`), in the debug build from Story 10.40 and in every build from Story 10.42; until Story 10.42 merges, release builds keep `ContinuousFaceletMapper`. `FreeFaceScan` keeps no state between frames beyond a bounded window of face reads; groups reads per face by centre and outer stickers in any rotation; names six colours by order around the scan's own centres (least colourful is white, the rest by hue), never from fixed values or a saved calibration; takes touch votes from two-face frames, only from reads whose rotation is certain; and searches the face rotations for cubes that are legal with the stickers exactly as read. It publishes a cube only when exactly one fits, never corrects a sticker and never publishes a partial net. The detector, the lattice fitter, the sampler and the neutral observation boundary are unchanged. *(Story 10.42, 2026-12-07, applying SCP 2026-12-06 quick-scan-free-order-back-end after the PO's switch call: every build, release included, now reads Quick Scan with the free-order reader; the continuous mapper is removed, and the SCP 2026-12-06 notes here describe every build, not only debug.)*
      - **Case recognition** *(amended SCP 2026-12-04 recognize-case-grid-scan)*: reads a whole validated cube from the Guided 6-face Scan (or the Manual Cube Editor) and names the Case through `LastLayerMatcher` (AD-19); it needs no model. *(2026-12-05, GH #559: the legacy 2-corner pipeline, which SCP 2026-12-04 had kept for the `debug` and `cornerR8` build types pending removal, is removed: its `app/src/camera/corner/` source set, `LiteRtCornerDetector` and the two-corner Case capture. `corner_keypoints.tflite` moved to `tools/corner-model/` for the offline tooling; no build composes it.)*
      - OpenCV remains rejected on size (NFR-11). Native `.so` size gates count the largest single Play delivery ABI (`arm64-v8a`) and enforce NFR-11 (`< 30 MB`) plus 16 KB ELF page alignment (`targetSdk 36`).
    - **Retired Story 10.23 shadow sticker reader** *(SCP 2026-11-24 continuous-quick-scan, Story 10.31)*: `app/src/camera/debug/sticker/` (`sticker_reader.tflite`, toggle, `CapturedFaceObserver` hook) is removed because it failed Story 10.23's safety bar and continuous Quick Scan replaces it with the pure-JVM `ContinuousFaceletMapper`. `ShadowReaderPolicy` remains in `build-logic` as a non-debuggable release guard rejecting any `sticker_reader*.tflite` asset or `dev/cubentia/app/camera/sticker/` class. *(Story 10.42, 2026-12-07: superseded; `ContinuousFaceletMapper` is removed and `FreeFaceScan` is the reader in every build, per SCP 2026-12-06.)*
  - **Assembly and classification:**
    - In `:core:domain`, `ScanAssembler` stays the sole sample rotator for Guided 6-face Scan, the Manual Cube Editor's per-face rotation (SCP 2026-11-20, #253), Story 10.16 per-face retake, and the Quick Scan → Guided Scan hand-over that keeps captured faces (#198). For a completed continuous Quick Scan, `ContinuousFaceletMapper` in `:core:domain` resolves mutual 6-face orientation across shared edges and emits canonical `Orientation.HOME` (`WHITE` on U, `GREEN` on F) `Facelets` + typed per-face evidence directly into `ScanReview` (and exports confirmed faces in `ScanAssembler`'s kept-face format for Story 10.17 Guided handover without reclassifying kept faces) *(SCP 2026-11-24 continuous-quick-scan)*. *(SCP 2026-12-06 quick-scan-free-order-back-end: where `FreeFaceScan` is the reader, it emits a `CubeState` reached through `CubeValidator`, shown in `ScanReview`, and exports no kept faces; the Guided hand-over from Quick Scan then asks for all six faces. The live continuous Quick Scan stops reading the saved calibration, so from Story 10.42 `load()` (AD-10) is read only by the calibration screen.)* A sample with no `upNeighborColor` gets the quarter turn that makes the six faces a state `CubeValidator` accepts; when no turn or more than one distinct state fits, it reports the faces involved for a re-prompt with a named top and never guesses (Story 10.14, SCP 2026-11-16). With no valid state it reports them only when they are at most `MAX_REPROMPT_FACES` (2); more go to review with the best fit and no re-prompt (SCP 2026-11-19, #164). *(Story 10.42, 2026-12-07: superseded; `ContinuousFaceletMapper` is removed and `FreeFaceScan` is the reader in every build, per SCP 2026-12-06.)*
    - `StickerClassifier` receives the calibration as a parameter.
    - The result is `ScanResult` = `Full(Facelets + confidence)` or `Partial(...)`.
  - **Acceptance:** the reducer rejects `ScanAccepted` unless:
    - a `Full` result is valid;
    - every `UNCERTAIN` sticker has been corrected or confirmed by the Learner;
    - `basedOnRevision` is current.
  - **Scan flow:** a sub-flow that returns `ScanOutcome {Accepted, Cancelled, FellBackToEditor}` to its caller through a typed navigation result. Only the caller dispatches it. The scan flow never touches a session.
  - **Color Calibration:** owned by `CalibrationRepository`, and written only by the `UpdateCalibration` and `ResetCalibration` use cases. It is never stored in `SessionState` or a Checkpoint.
    - **Saved-calibration torch rule** *(Story 10.21, applied to the continuous reader by Story 10.37 E9; restored here by SCP 2026-12-03 po-decisions-508-documents, PO decision 2026-11-27; readers as of SCP 2026-12-03 po-torch-readers)*: a saved calibration is tagged with the torch actually lit when it was saved (the calibration torch toggle starts off wherever calibration is opened, from Settings or from any scan review *(PO decision 2026-12-05; SCP 2026-12-05 po-calibration-torch-off)*, locks from the first kept swatch, and *Keep* waits until the camera has applied the wanted torch), and an untagged one counts as torch-off. In the live continuous Quick Scan the saved calibration is only a fallback that anchors the cube's orientation when the built-in 3–5-centre anchor fails: it is never latched, an ambiguous six-centre solve bars it, every observed centre must match it, and its tag must equal the torch the camera reports applied. A torch change after centre evidence exists turns it off, and revokes an anchor it made, until the map is reset. Face capture in the Guided 6-face Scan (a full Quick Check included) and the partial Quick Check never lights the torch, and both read only the torch-less calibration (AD-10 `loadTorchless()`): they never use a torch-on one, and a torch-on save keeps the torch-off one. The same holds for Quick Scan's review and its retakes when the scan's own six centres are not valid, and its face-by-face hand-over *(PO decision 2026-12-03; SCP 2026-12-03 po-torch-readers; the corner Case capture, once also listed here, was removed on 2026-12-05, GH #559)*: they classify only with the torch-less calibration, and a torch-on save keeps it for them. The latest saved calibration (AD-10 `load()`) is read only by the live continuous Quick Scan's fallback above, whose tag must equal the lit torch, and by the calibration screen.
    - **Run-scan colors** *(GitHub #172; recorded by SCP 2026-12-03 po-decisions-508-documents)*: `SessionHost` keeps, in memory only, the six centres that an accepted Guided 6-face Scan measured when it read with no calibration loaded (none saved, only a torch-on one, or a failed read). They are not Color Calibration and are never in `SessionState`, a `SessionSnapshot`, a Checkpoint or a store. They are set and expired only inside `SessionHost.dispatch` on the reducer's confined dispatcher. Set: when a start-scan event that carries them (`EditorEntered`, or `SolvePlaybackStarted` with `fromAcceptedScan`) is applied and leaves an active session that is not awaiting confirmation. Dropped, unless that same event sets new ones: when a session starts, restores or ends or goes idle, when the cube awaits confirmation again, and on a switch back to virtual. Any other event keeps them, an ignored one and an `EditorEntered` typed in a Lesson's manual editor included. A playback restart on the same input keeps them only because its caller passes them back with the new start event; the re-solve from a mismatch passes none. Centres returned by a full Quick Check that answers a pending request are not taken. They serve only a partial Quick Check, and only when `loadTorchless()` returns no calibration (a loaded one always wins). A check read with them is evidence only if it captured at least one plain centre and every plain centre matches the run's colour for it (light unchanged); otherwise its faces are asked once more and, if the light still differs, none counts. The continuous Quick Scan never receives them.
  - **Frames:** never persisted or sent anywhere by any release or benchmark build. Until Story 10.35, a **debug-only** fixture recorder (the former `spikeScan` activity) exported `FaceSample` JSON with ground truth, and from Story 10.12 a downscaled frame per face, to `Fixtures/live/` (SCP 2026-11-15). It is retired (SCP 2026-11-26 retire-recorder), and its fixtures stay as read-only evidence for the `:core:domain` evaluation readers. *(SCP 2026-11-25 continuous-fixture-recorder, amended SCP 2026-11-26, Story 10.34:)* on operator request the **debug build's Quick Scan**, with the same screen, camera configuration and pipeline a Learner uses, may keep one bounded continuous session (the ordered detector inputs, plus the sampled observations and a manifest) in app-specific debug storage, and an operator copies curated sessions into `Fixtures/continuous/` under a CI-enforced fixture size limit. *(SCP 2026-12-05 po-protect-repo-frames:)* the stored detector input stays exact on the operator's device, and each stored image's frame records what of it the camera preview showed. A copy into the repository (`Fixtures/continuous/`, `docs/evidence/`) is made with `tools/continuous-session-copy.py`, which blanks everything outside that region and marks the copy, or refuses the images when it cannot (no recorded region); a CI gate fails a committed session image that keeps anything else or has no region. A blanked copy replays state only: image replay needs the original recording and refuses the copy. The writer and its Rec control are reached only through optional bindings that the debug camera source set provides; shipped `continuous/` code holds no writer, and a source-set test fails if a frame writer reaches a release or benchmark build. Observation (state) replay runs in the `:core:domain` evaluation source set on neutral observations only; image replay through the LiteRT detector runs only as an instrumented debug test, because LiteRT cannot run in a JVM source set.

### AD-10 — Persistence: snapshots, checkpoints and append-only logs

- **Binds:** FR-12, FR-17, FR-19, FR-20, FR-27, NFR-6
- **Prevents:** lost resume points; checkpoint races; duplicate Attempts; stale content restored by index; two owners of status data.
- **Rule:**
  - **Two saves, two purposes:**
    - A `SessionSnapshot` is written on every committed transition, for process death.
    - A `Checkpoint` is written at Objective boundaries and survives disturbances (FR-12).
    - Both are keyed by `SessionKind`. Only `LESSON`, `PRACTICE` and `TWO_LOOK` resume on cold start.
  - **Checkpoint format:** a versioned DTO (`checkpointFormat`, `contentRevision`, content **IDs**, `Facelets` + orientation strings, history as Notation, mode). It is never the raw `SessionState` and never embeds content.
    - Restore resolves the IDs against the loaded content. On a revision mismatch or a missing ID, it falls back to the start of the Lesson with the stored cube, and tells the Learner.
    - A restored physical session always lands in `PhysicalAwaitingConfirm`, with `observed` cleared and no effects resumed.
    - Every format bump ships with a decoder for the previous format and a round-trip test.
  - **Writes:**
    - All writes go through one serial writer.
    - Snapshot writes are conditional on `revision`.
    - When one transition produces log rows and a snapshot, they are written in one transaction.
    - Log rows carry an idempotency key `(sessionId, revision)`.
  - **Append-only logs:**
    - `attempt` is written only from the reducer's `AttemptStarted` / `AttemptEnded(objectiveId, outcome, errors, hints, assistanceLevel)` effects.
    - `progress_event` has the types `LessonCompleted`, `StageSkippedByCheck`, `StageSkippedByPlacement`, `StageSkippedByChoice`, `StageUnlocked` and `ProgressReset(epoch)`. Stage status and Mastery are pure functions over the current epoch.
    - `StageSkippedByChoice` (SCP 2026-11-20, #209) records a Stage the Learner skipped by choosing an entry level, with no check. It counts as *skipped* (◇ *Skipped*), never *mastered*, exactly like `StageSkippedByCheck`.
    - **Only add, never downgrade (SCP 2026-11-20, #252):** `PlaceFromScan` and `ChooseEntryLevel` may run on any existing progress. They append `StageSkippedBy…` only for earlier Stages that are `LOCKED` or `IN_PROGRESS`, and `StageUnlocked` only for a target that is not yet unlocked. They never write `ProgressReset`, never re-lock a Stage, and never touch Lesson completions, Checkpoints, attempts or Algorithm Statuses.
    - `algorithm_status_event` is keyed by `algorithmId` and written only by `SetAlgorithmStatus`.
  - **Preferences:** written only by `UpdatePreference`.
  - **Changes and deletes:** append-only log rows are never updated. The only deletes are the Learner's scoped resets (progress, calibration, preferences). *Reset progress* also ends the live session and deletes its snapshot (SCP 2026-11-10).
  - **Color Calibration rows (PO decision 2026-12-03, `#501`: keep both):** the calibration table holds up to two rows, by primary key, with no schema change. Id 1 is the latest saved calibration. A torch-on save over a torch-off (or untagged) id 1 first copies it to id 2, in the same transaction. A save replaces rows in place and never deletes; the calibration reset erases both. So id 2 may hold an older calibration, which is not read while id 1 is torch-off or untagged. Only `CalibrationRepository` keeps and selects the rows, through two reads:
    - `loadTorchless()`, used by the Guided 6-face Scan (a full Quick Check included), the partial Quick Check, Quick Scan's review and retakes when the scan's own six centres are not valid, and its face-by-face hand-over *(the Quick Scan readers per PO decision 2026-12-03; SCP 2026-12-03 po-torch-readers; the corner Case capture, once also listed here, was removed on 2026-12-05, GH #559)*: id 1 unless it is tagged torch-on, else id 2, else no calibration. These readers never classify with a torch-on calibration.
    - `load()`, read only by the live continuous Quick Scan's fallback (AD-9: its tag must equal the lit torch) and the calibration screen: id 1.
  - **Ending a session (SCP 2026-11-10, session-end deferrals):** an ordinary end (closing practice, finishing a Lesson) deletes nothing. It writes an *ended* snapshot for that session through the revision-conditional snapshot write; restore treats it as no snapshot. A failed end write stays pending and is retried until it is saved or a later snapshot write supersedes it.
  - **Room:** each Room schema change ships with a migration and a migration test. Color Calibration arrives as a Room table in schema 8 (migration 7→8, Story 10.4); its reset is the Learner-scoped delete above.

### AD-11 — DI, concurrency, time and randomness

- **Binds:** all
- **Prevents:** framework annotations in the core; races on session state; tests that can't be reproduced.
- **Rule:**
  - Hilt is used only in `:app`. `:core:*` use plain constructor injection.
  - The reducer runs on one confined dispatcher. Search and classification run on `Dispatchers.Default`, and I/O on the serial writer.
  - Scrambles are generated by the `NewScramble` use case through `RandomSource`. They enter a session as an explicit `List<Move>`.
  - Seeds are used only to reproduce tests, never persisted in place of Moves.

### AD-12 — Errors are values

- **Binds:** all
- **Prevents:** exceptions or nulls standing in for domain outcomes; effect failures crashing the loop.
- **Rule:**
  - Domain and port functions return sealed results.
  - "Unknown" is an explicit variant.
  - Exceptions are reserved for programmer error.
  - Effect-handler failures are caught and dispatched as `…Failed` events.

### AD-13 — Offline and privacy are build-enforced

- **Binds:** NFR-5, NFR-8, PRD §7
- **Prevents:** a dependency quietly adding network access, analytics or cloud backup; a release asking for the camera, or carrying camera or ML code, for a feature that is OFF.
- **Rule:**
  - The merged manifest declares no `INTERNET` permission, and no runtime permission while all camera flags are OFF.
  - **Camera (SCP 2026-11-14):** a release declares `CAMERA`, plus `uses-feature android.hardware.camera.any required="false"`, only when its build type has a camera flag above OFF (AD-18). `CAMERA` is then the only runtime permission. With all camera flags OFF, `releaseRuntimeClasspath` has no `androidx.camera:*` and no ML or CV runtime.
  - It sets `android:allowBackup="false"`, with `dataExtractionRules` that exclude everything.
  - Release logs never contain Cube States or samples from scans.
  - A CI check fails on any violation, or on any dependency from the analytics/ads/crash-SDK denylist. ML Kit (`com.google.mlkit:*`) and Play-services ML (`com.google.android.gms:play-services-mlkit*`) are on that denylist.
  - The public privacy policy (website repository, Epic 13) states the same facts. `docs/privacy-facts.json` is derived from the release merged manifest and the SDK denylist, `:app:checkPrivacyFacts` fails the build when it is stale, and the website's CI fails, and does not deploy, when the page disagrees with it. With `CAMERA` present, the facts list `"runtimePermissions": ["android.permission.CAMERA"]`. With `CAMERA` present, the facts also carry `schemaVersion: 2` and the fixed fact `cameraFramesLeaveDevice: false`, so the site check forces the on-device camera sentence; without `CAMERA` they stay `schemaVersion: 1`, byte-identical. The website checks the facts at the app release tag named by its `APP_REF` repository variable, never at `main`, so the public policy follows what shipped (SCP 2026-11-14 Q8).

### AD-14 — Quality gates in CI

- **Binds:** NFR-4, NFR-11, NFR-12, PRD §7 gates 1–3
- **Prevents:** portfolio claims that the repo can't back.
- **Rule:**
  - **Every PR to `main`** must pass:
    - the build;
    - Spotless/ktlint;
    - Android lint, including accessibility checks;
    - JVM tests (unit, Kotest property tests, content schema/keys/predicates, Algorithm verification, solve corpus, recognition fixtures, transition table, checkpoint round-trip);
    - Kover ≥ 80% line coverage on `:core:*`;
    - the AD-13 checks;
    - an AAB size check against NFR-11.
  - **detekt 2.x** runs non-blocking until it has a stable release for Kotlin 2.4.
  - **Release tags** additionally run instrumentation, UI and renderer-sync tests.

### AD-15 — Build and release

- **Binds:** NFR-9, NFR-11, PRD §7
- **Prevents:** unreproducible releases; unreadable crash traces; lost signing keys.
- **Rule:**
  - **Signing:** AAB only, with Play App Signing. The upload keystore lives in GitHub Actions secrets.
  - **Build types:**
    - `debug` includes StrictMode, every feature flag whose entry point is wired in the main app (AD-18), and the debug camera source set, which holds the Quick Scan session recording mode (AD-9). Debug-only source sets hold developer tools only (session recording, diagnostics, benchmark harnesses); a Learner feature never lives only there, and a debug-only launcher is never a story's acceptance path (SCP 2026-11-16 main-app entry points).
    - `release` and `benchmark` use the release flag levels, so they carry the camera source set only when a release camera flag is above OFF (AD-18).
    - `release` uses R8 with resource shrinking, and its keep rules are owned by `build-logic`.
  - **Release flow:**
    - The R8 mapping file is uploaded with every release.
    - `versionCode` is the CI run number.
    - Development is trunk-based on `main`. A `vX.Y.Z` tag triggers the release workflow, which uploads to the internal track.
    - Promotion to closed testing and production is manual in Play Console.

### AD-16 — Stability and observability without telemetry

- **Binds:** NFR-1, NFR-9
- **Prevents:** each feature handling failures differently; ANRs going unnoticed.
- **Rule:**
  - Android vitals is the only field signal (NFR-8).
  - StrictMode runs in `debug` and flags disk or network access on the main thread.
  - Effect failures become events (AD-12), never crashes.
  - The Solver, classification and I/O never run on the main thread.

### AD-17 — Accessibility and adaptive layout

- **Binds:** NFR-7, NFR-13, FR-1
- **Prevents:** five sticker surfaces inventing different color-blind glyphs; gesture-only actions; layouts that diverge across screens.
- **Rule:**
  - **Sticker appearance:** one `StickerAppearance(Color) → {fill, glyph, pattern}` table in `:core:domain`. Every surface that draws stickers uses it: the renderer, the 2D net, the Manual Cube Editor, scan review and recognition diagrams.
  - **Non-gesture input:** every gesture action has a button equivalent (`MoveButtonBar`).
  - **Screen readers:** the cube exposes a semantics description derived from `CubeState`.
  - **Layout:** keyed on `WindowSizeClass`. Composables hold only ephemeral UI state.

### AD-18 — Feature flags for beta and cut order

- **Binds:** FR-5, FR-22, FR-27, FR-28, NFR-5, NFR-11, PRD §6.2 cut order and spike fallback
- **Prevents:** each epic implementing its own flag mechanism; an OFF feature still shipping its code or permission; scan shortcuts enabled without the scan pipeline; per-feature beta labels.
- **Rule:**
  - A `FeatureFlags` port maps a closed enum `{QUICK_SCAN, PLACEMENT, CASE_RECOGNITION, TEST_ME, CAMERA_SCAN, ADAPTIVE_ASSISTANCE}` to `{OFF, BETA, GA}`.
  - The levels are set per build type in `build-logic`.
  - The UI shows the beta label from the flag, through one shared BETA label component (introduced for *Test me*, #137/#141). No feature checks `BuildConfig` directly.
  - **Flags compose the build (SCP 2026-11-14; corner-model split SCP 2026-11-20; continuous split SCP 2026-11-24 continuous-quick-scan):** when a build type has `CAMERA_SCAN`, `QUICK_SCAN`, `PLACEMENT` or `CASE_RECOGNITION` above OFF, `build-logic` adds `app/src/camera/` (`kotlin/`, `assets/`, manifest) and CameraX dependencies to that build type; otherwise neither is added. LiteRT (`com.google.ai.edge.litert:litert`, excluding `ai-delivery`) is added whenever `isLiteRtEnabled` (the continuous model is composed), with one model source set:
    - **`QUICK_SCAN` above OFF** (`isContinuousModelEnabled`) composes **`app/src/camera/continuous/`** (`kotlin/`, `assets/sticker_centers_v2_int8.tflite` `378,288 B`, manifest).
    - Thus every release and benchmark build, at any `CASE_RECOGNITION` level, ships at most one model, `sticker_centers_v2_int8.tflite` (`369.4 KB`). `CameraClasspathPolicy`, `CameraSizePolicy` / `CheckCameraSizeTask` and `ShadowReaderPolicy` enforce the camera composition and size rules in CI.
    - *(2026-12-05, GH #559: the second model source set, `app/src/camera/corner/`, which SCP 2026-12-04 recognize-case-grid-scan had limited to the `debug` and `cornerR8` build types, is removed, and its model left the app build (AD-9). `cornerR8` remains as the opt-in, never-shipped R8 test build type of the sticker-center detector.)*
  - `PLACEMENT`, `QUICK_SCAN` and `CASE_RECOGNITION` may be above OFF only when `CAMERA_SCAN` is above OFF in the same build type. `build-logic` fails the build otherwise, naming the flag.
  - **Debug levels follow wiring (SCP 2026-11-16 main-app entry points):** `debug` raises a flag above OFF (normally to GA) only once that flag's entry point is wired in the main app, in the same PR. A raised flag never shows a dead or unconnected entry point, and a feature is accepted on the main app build, not through a debug-only launcher.

### AD-19 — One last-layer matcher

- **Binds:** FR-17, FR-18, FR-28
- **Prevents:** the Library, the verification test, recognition and 2-look predicates each defining Case patterns and AUF differently.
- **Rule:** `LastLayerMatcher` in `:core:domain` is the only definition of Case patterns and AUF. It is used by the FR-18 verification, diagram derivation, FR-28 and the 2-look predicates.
- **Algorithm-use judge (SCP 2026-11-10):** `TwoLookSolve` decides whether an LL solve used only 2-look Algorithms, U adjustments and rotations, by comparing Move effects. It answers *which Algorithms were used*, not *which Case this is*, and must not define Case patterns or AUF itself. A test pins the two: every 2-look Lesson Demonstration scores 0 off-path Moves under `TwoLookSolve`, and its result satisfies the Lesson's matcher-built predicate.
  - **Canonical frame:** the LL is the face opposite the solved F2L color (YELLOW for the Course), rotated to U.
  - **OLL** is matched by orientation mask under pre-AUF `U^k`.
  - **PLL** is matched by permutation under pre- and post-AUF and under `y^k` viewing.
  - **Partial views** return the full candidate set.

### AD-20 — Shared playback, generated notes

- **Binds:** FR-6, FR-16, FR-18
- **Prevents:** three Demonstration players with different controls; free-text notes claiming a strategic purpose for Solver output (Principle 3).
- **Rule:**
  - One pure `PlaybackController` over `List<Move>` (play, pause, step, back, replay, speed) drives Demonstrations, Solution Playback and the Library through `CubeRenderer`. It is never checkpointed.
  - Solution Playback text comes only from `MoveNote.of(move): Text`.
  - **Segments (SCP 2026-11-20, #208, #210):** a Move list may be split into labeled segments (*Set-up* and *Algorithm* for Algorithm practice; a Stage or Case for a method-aware solution, AD-21). A segment label is a content `Text` key naming the Stage, Case or segment kind; it names *what is practiced*, never claims why a Solver Move was chosen. Per-Move notes still come only from `MoveNote`.

### AD-21 — Method-aware solutions come from the Course, not the Solver

- **Binds:** FR-30, FR-16, FR-17, FR-18 *(SCP 2026-11-20, #210)*
- **Prevents:** re-labelling Kociemba output as a beginner solve (Principle 3, AD-8); method logic forked from the Course's predicates; a second definition of Case patterns.
- **Rule:**
  - `MethodSolve` in `:core:domain` builds a method-aware solution as an ordered list of segments, each `(tag: StageId | CaseId, moves)`. It never calls `CubeSolver`, and AD-8 is unchanged: the Solver still only finds paths.
  - First-two-layer segments follow the Course's Stage completion predicates in order (AD-6), each found by the bounded `preservedPieces` search that `RecoveryPlanner` uses, so a segment never breaks a piece an earlier segment placed.
  - Last-layer segments use `LastLayerMatcher` (AD-19) and Library Algorithms only: beginner (Stages 5–6 Lessons' Algorithms), 2-look (the 2-look Lessons' Algorithms) or full OLL + PLL (one Algorithm per Case). When several fit, an Algorithm with Algorithm Status *Learning* or *Learned* wins.
  - It runs as an Effect with a timeout, like `SolveCube` (AD-8: 3 s; 5 s in debuggable builds), and every result is re-verified by applying it to its input before it is shown. After solver preparation, one throwaway `MethodSolve` warm-up runs off-main, untimed and cancellable, outside the deadline; its result is discarded and never reaches a session. *(SCP 2026-11-27 solver-deadline-tier)*
  - Playback is a `SOLVE_PLAYBACK` session through the shared `PlaybackController`, with AD-20 segment labels.

## Ownership Matrix

| Entity / state | Single writer | Store |
| --- | --- | --- |
| `virtual` / `expected` / `observed` | `LearningSession` reducer | memory + `SessionSnapshot` |
| Checkpoint | reducer effect `PersistCheckpoint` | Room |
| Attempt | reducer effects `AttemptStarted` / `AttemptEnded` | Room (append-only) |
| Stage progress | `CompleteLesson`, `PassSkipCheck`, `PlaceFromScan`, `ChooseEntryLevel` (SCP 2026-11-20), `ResetProgress` | Room `progress_event` |
| Algorithm Status | `SetAlgorithmStatus` | Room `algorithm_status_event` |
| Color Calibration | `UpdateCalibration`, `ResetCalibration` | Room (schema 8, Story 10.4) |
| Run-scan colors (AD-9, GitHub #172) | `SessionHost.dispatch` | memory only (never persisted) |
| Preferences | `UpdatePreference` | Room / DataStore |
| Certainty | `tutor/Assess` | in `TutorDecision` |
| Content | build (JSON resources) | read-only |
| Feature flags | `build-logic` per build type | read-only |
| Free cube `MoveHistory` | `reduceFreeCube` (dispatched by `FreeCubeViewModel`) | memory only (not persisted) |

## Consistency Conventions

| Concern | Convention |
| --- | --- |
| Naming | PRD Glossary terms verbatim in type names. Ports are named `…Repository`, `…Solver` or `…Source`. Use cases are verb phrases. Packages start with `dev.rubikxplorer.<module>.<area>` [ASSUMPTION: package root]. |
| Content IDs | kebab-case and stable: `stage-02-first-cross`, `lesson-02-03`, `case-oll-45`, `alg-oll-45-a`. |
| Moves & colors | `Face` = `U R F D L B`. `Color` = `WHITE YELLOW GREEN BLUE RED ORANGE`. Standard scheme; home orientation per AD-2. |
| Data formats | Content and fixtures are UTF-8 JSON with `schemaVersion`. Instants are stored as UTC epoch ms. Cube states are stored as a 54-character facelet string plus an orientation ID. |
| State mutation | Only through the `SessionEvent` reducer, or through the single writers in the Ownership Matrix. |
| Errors / text | Sealed results; user-facing text is `Text(key, args)` (AD-6). |
| Logging | A `Logger` port, implemented only in `:app`. Release builds never log scan data. |
| Tests | Same package as the subject. Fixtures live in `src/test/resources/fixtures/`. Property tests use pinned seeds. JVM tests run on JUnit Jupiter; instrumented tests run on the AndroidX JUnit4 runner. |
| Commits | Conventional Commits. |

## Stack

*Verified 2026-10-29.*

| Name | Version |
| --- | --- |
| Kotlin (KGP + compose + serialization plugins) | 2.4.21, pinned on the root build classpath |
| Android Gradle Plugin | 9.5.0 (built-in Kotlin: no `kotlin-android`, no kapt) |
| Gradle / JDK toolchain | ≥ 9.6.0 / 17 |
| compileSdk / targetSdk / minSdk | 37 / 36 / 29 |
| Compose BOM | 2026.09.00 (Compose 1.12.1, Material3 1.4.0) |
| Hilt / KSP | 2.60.1 / 2.3.12 [ASSUMPTION: KSP compatibility with Kotlin 2.4.21 to confirm at scaffold] |
| Room | androidx.room3 3.0.3 (KSP) |
| CameraX | 1.6.2 |
| LiteRT | `com.google.ai.edge.litert:litert` 2.3.2 (`app/src/camera/continuous/` gated on `QUICK_SCAN` above OFF: clean-room `sticker_centers_v2_int8.tflite` `369.4 KB` INT8, 2 XNNPACK threads, SCP 2026-11-24 continuous-quick-scan; Story 10.23 debug shadow sticker reader retired; legacy corner source set removed and its model moved out of the app build 2026-12-05, GH #559) |
| kotlinx.serialization / coroutines | 1.12.0 / 1.11.0 |
| 3D rendering | custom OpenGL ES 3.0 on `GLSurfaceView`, no dependency; the manifest declares `glEsVersion 0x00030000` as required (OQ-3, Story 1.8 spike) |
| Reference devices | minimum Lenovo Tab M10 Plus 3rd Gen (TB128XU, Snapdragon 680, 4 GB, Android 13 / API 33), mid Samsung Galaxy S24 FE (ARCH-OQ-1, PO 2026-10-30; minimum replaced 2026-11-12, sprint-change-proposal-2026-11-12-lenovo-minimum-reference; supersedes the PRD §5 device assumption). The Galaxy Tab S7 FE 5G (minimum until 2026-11-12) is an additional compatibility device. API 29–30 coverage is emulator-only. Recognition pass/fail is decided on the Lenovo Tab M10 Plus 3rd Gen and the Galaxy S24 FE; the Galaxy Tab S7 FE reports only; emulator cameras are never acceptance evidence (SCP 2026-11-14 Q12). |
| Solver | own clean-room Kotlin Kociemba (no dependency) |
| Testing | JUnit Jupiter 6.1.x, Kotest 6.2.6, Compose UI test (AndroidX JUnit4), Kover 0.9.11 |
| Lint / format | Spotless 8.10.x + ktlint 1.8.0, Android lint, detekt 2.0.0-alpha (non-blocking) |
| CI | GitHub Actions |

## Structural Seed

```text
RubikXplorer/
  settings.gradle.kts
  gradle/libs.versions.toml
  build-logic/                         # convention plugins: jvm-core, android-app, quality, release (R8 keep rules, flags)
  core/
    domain/src/main/kotlin/…/
      cube/                            # CubeState, Orientation, Move, Notation, Facelets, CubeValidator
      content/                         # Stage, Lesson, Case, Algorithm models + loader
      predicate/                       # sealed Predicate + preservedPieces + ObjectiveProgress
      tutor/                           # Assess, CandidateEnumerator, ErrorCategory, HintLadder, AdaptivePolicy, Mastery
      lastlayer/                       # LastLayerMatcher
      recognition/                     # FaceSample, ScanAssembler, StickerClassifier, ScanResult, continuous/ (FaceLatticeFitter, ContinuousFaceletMapper removed by Story 10.42 on 2026-12-07), freeface/ (FreeFaceAssembler, FreeFaceScan; SCP 2026-12-06)
      playback/                        # PlaybackController, MoveNote
      appearance/                      # StickerAppearance
    domain/src/main/resources/content/ # schema/, stages/, algorithms/, tutor-config.json, strings/en.json
    solver/                            # two-phase: coordinates, move tables, pruning tables, search
    application/src/main/kotlin/…/
      session/                         # SessionState, SessionEvent, reduce(), Effect, TRANSITIONS.md
      usecase/                         # SolveCube, PlanRecovery, PlaceFromScan, RecognizeCase, SetAlgorithmStatus, …
      port/                            # CubeSolver, *Repository, FeatureFlags, Clock, RandomSource, Logger
  app/src/main/kotlin/…/
    session/                           # SessionHost (@Singleton)
    ui/{home,course,lesson,physical,solve,scan,library,progress,settings}/
    render/                            # Net2DRenderer (P0.1), OpenGL ES renderer, GestureInterpreter host
    data/                              # Room db, DAOs, serial writer, repositories
    di/
  app/src/camera/                      # build-time camera source set, only for build types with a camera flag above OFF (AD-18)
    AndroidManifest.xml                # CAMERA + uses-feature android.hardware.camera.any required="false"
    kotlin/…/camera/                   # CameraX adapter → FaceSample; StickerCenterDetector seam; scan port binding (debug/: Quick Scan session recording)
    assets/                            # camera-only assets (absent when all camera flags are OFF)
    continuous/{kotlin,assets}/        # LiteRT v2 INT8 sticker-center detector + sticker_centers_v2_int8.tflite, only when QUICK_SCAN is above OFF (AD-9, AD-18)
```

```mermaid
erDiagram
  STAGE ||--o{ LESSON : contains
  LESSON }o--o{ ALGORITHM : references
  CASE ||--|{ ALGORITHM : "solved by"
  LESSON ||--o{ ATTEMPT : "recorded against"
  LEARNER_PROFILE ||--o{ PROGRESS_EVENT : logs
  LEARNER_PROFILE ||--o{ ALGORITHM_STATUS_EVENT : logs
  LEARNER_PROFILE ||--o{ CHECKPOINT : "one per SessionKind"
  LEARNER_PROFILE ||--o{ SESSION_SNAPSHOT : "one per SessionKind"
  LEARNER_PROFILE ||--o{ COLOR_CALIBRATION : "has up to two: latest, kept torch-off"
  LEARNER_PROFILE ||--o| PREFERENCES : has
```

```mermaid
graph LR
  dev[Developer] -->|PR to main| ci[GitHub Actions: AD-14 gates]
  ci -->|tag vX.Y.Z: signed AAB + mapping| play[Play Console internal track]
  play -->|manual| closed[Closed testing: pilot]
  closed -->|manual| prod[Production]
  prod --> device[Learner device: offline, no backup]
  device -. Android vitals only .-> play
  dev -->|PR to site repo| site[GitHub Pages: website + privacy policy]
  site -. privacy URL .-> play
```

## Capability → Architecture Map

| Capability / Area | Lives in | Governed by |
| --- | --- | --- |
| FR-1–FR-3 Interactive cube | `render/`, `cube/`, reducer | AD-2, AD-3, AD-4, AD-7, AD-17 |
| FR-4–FR-6 Course, Teaching Modes, Demonstrations | content, `predicate/`, `tutor/`, `playback/` | AD-6, AD-3, AD-20 |
| FR-7–FR-9 Physical-cube Mode | reducer and Sync State Machine | AD-3, AD-5 |
| FR-10–FR-13 Diagnosis, hints, recovery, adaptation | `tutor/`, `PlanRecovery` | AD-5, AD-6, AD-8 |
| FR-14–FR-16 Editor, Solver, playback | `CubeValidator`, `:core:solver`, `SolveCube` | AD-2, AD-8, AD-20 |
| FR-17–FR-18 2-look LL, Library (and Algorithm practice on a real cube, SCP 2026-11-20) | content, `lastlayer/`, `ui/library` | AD-3, AD-6, AD-19, AD-20 |
| FR-30 Method-aware solutions | `MethodSolve`, `ui/playback` | AD-21, AD-6, AD-19, AD-20 |
| FR-19–FR-20 Progress, mastery | Room logs, `tutor/Mastery` | AD-10 |
| FR-21–FR-24 Scan capture, validation, calibration (v1.0, flag-gated) | `app/src/camera/`, `recognition/` | AD-9, AD-2, AD-17, AD-18 |
| FR-25–FR-28 Scan uses (v1.0, flag-gated) | `SolveCube`, `ConfirmPhysical`, `PlaceFromScan`, `RecognizeCase` | AD-9, AD-5, AD-19, AD-18 |
| NFR-1–NFR-3, NFR-9 Performance and stability | reducer bounds, effects, vitals | AD-3, AD-8, AD-16 |
| NFR-4, NFR-11, NFR-12 Correctness, size, quality | CI | AD-14, AD-15 |
| NFR-5, NFR-8 Offline and privacy | manifest, CI, `docs/privacy-facts.json`, website repo | AD-13 |
| NFR-7, NFR-13 Accessibility and layout | `appearance/`, UI | AD-17 |
| NFR-10 Localization | content strings | AD-6 |

*(SCP 2026-11-25 retire-v1-1: v1.1 is retired; v1.0 scope.)*

## Deferred

- **Performance on the reference devices:** Story 1.11 measured GL frame timing on both reference devices, and Story 12.2 ran the full performance and compatibility pass (`docs/benchmarks.md`). The solve corpus uses a JVM benchmark. GL frame timing uses the in-app per-frame log from the GL thread (`onDrawFrame` intervals), optionally traced for Macrobenchmark's `TraceSectionMetric`, because `FrameTimingMetric` and `FrameMetrics` do not see `GLSurfaceView` frames. It covers View Rotation as well as face turns (NFR-2). A physical-device p90 above 33.3 ms reopens the rendering choice, which stays behind `CubeRenderer` (AD-4). The minimum reference device is a budget tablet (Lenovo Tab M10 Plus 3rd Gen). Its Story 1.11 and 12.2 methods were re-run on 2026-11-12: frame-interval p90 18.35 / 19.66 ms, so the AD-4 choice holds, and the full NFR-1/2/3/13 pass is in `docs/benchmarks.md` § Additional device. Story 1.11's and 12.2's Galaxy Tab S7 FE results are dated evidence from when it was the minimum device. The 2D net (`Net2DRenderer`) NFR-2 baseline was not measured, because the Macrobenchmark target no longer draws a 2D net. The PO waived it for v1.0 on 2026-11-10, and it is v1.0 scope; not a tag gate (#106).
- **Camera Cube Recognition** (AD-9, FR-21 – FR-28) is in progress for v1.0, flag-gated (`sprint-change-proposal-2026-11-14-v1-1-camera`; deferred from v1.0 by `sprint-change-proposal-2026-11-08-vision-deferral`). Release keeps every camera flag OFF until Story 10.11 raises one.
- **Solver internals** (coordinate encoding, the search depth limit): decided in the solver epic, within AD-8's 3 s timeout (5 s in debuggable builds only) and NFR-11. Pruning-table delivery is decided by Story 3.8: bundled, with first-run generation as a fallback only if the asset is invalid (`.memlog.md:72`, `docs/pruning-tables.md`).
- **`RecoveryPlanner` search** (bounded IDA* over `preservedPieces`): decided in the FR-12 epic, within AD-3, AD-5 and AD-8.
- **Splitting `:app` into feature modules:** after P0.3.
- **Tutor configuration values** (`maxDepth`, `moveSet`, hint and mastery thresholds): set as content data during curriculum authoring.
- **FR-29 drill training (P1)** and any per-Algorithm mastery: deferred to P1, alongside alternative Algorithms per Case.
- **Content-authoring tooling:** MVP uses hand-edited JSON validated by tests.

*(SCP 2026-11-25 retire-v1-1: v1.1 is retired; v1.0 scope.)*
