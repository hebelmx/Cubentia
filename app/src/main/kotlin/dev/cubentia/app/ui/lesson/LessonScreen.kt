package dev.cubentia.app.ui.lesson

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import dev.cubentia.app.R
import dev.cubentia.app.content.CatalogEntry
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.LocalPreferenceStore
import dev.cubentia.app.preferences.LocalRenderStyle
import dev.cubentia.app.render.Cube3DRenderer
import dev.cubentia.app.render.CubeRenderer
import dev.cubentia.app.render.NetEmphasis
import dev.cubentia.app.render.PresentationItem
import dev.cubentia.app.render.RenderStyle
import dev.cubentia.app.render.ViewRotatedBadge
import dev.cubentia.app.scan.QuickCheckCapture
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.session.toItems
import dev.cubentia.app.ui.components.PhysicalModeSwitch
import dev.cubentia.app.ui.editor.EditorDiscardDialog
import dev.cubentia.app.ui.editor.ManualCubeEditor
import dev.cubentia.app.ui.editor.editedFrom
import dev.cubentia.app.ui.freecube.MoveKeyBar
import dev.cubentia.app.ui.freecube.ToolbarButton
import dev.cubentia.app.ui.freecube.ViewControls
import dev.cubentia.app.ui.shell.WindowWidthClass
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.Radii
import dev.cubentia.app.ui.theme.Spacing
import dev.cubentia.application.port.FlagLevel
import dev.cubentia.application.session.CubeMode
import dev.cubentia.application.session.Effect
import dev.cubentia.application.session.GuidedRecovery
import dev.cubentia.application.session.Presentation
import dev.cubentia.application.session.SessionEvent
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.session.SessionState
import dev.cubentia.application.session.SyncState
import dev.cubentia.application.usecase.PlanRecovery
import dev.cubentia.domain.content.AlgorithmId
import dev.cubentia.domain.content.Lesson
import dev.cubentia.domain.content.Stage
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.content.TextKey
import dev.cubentia.domain.cube.CubeState
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.Facelets
import dev.cubentia.domain.cube.Move
import dev.cubentia.domain.cube.Notation
import dev.cubentia.domain.input.MoveIntent
import dev.cubentia.domain.lastlayer.RecognitionDiagram
import dev.cubentia.domain.playback.Demonstration
import dev.cubentia.domain.playback.DemonstrationResult
import dev.cubentia.domain.predicate.CubeSummary
import dev.cubentia.domain.predicate.Piece
import dev.cubentia.domain.tutor.AssistanceLevel
import dev.cubentia.domain.tutor.Certainty
import dev.cubentia.domain.tutor.HintLadder
import dev.cubentia.domain.tutor.HintRung
import dev.cubentia.domain.tutor.Mastery
import dev.cubentia.domain.tutor.ProgressEvent
import dev.cubentia.domain.tutor.Recovery
import dev.cubentia.domain.tutor.RecoveryOffer
import dev.cubentia.domain.tutor.StageProgress
import dev.cubentia.domain.tutor.TeachingMode
import dev.cubentia.domain.tutor.Tutor
import dev.cubentia.domain.tutor.TutorDecision
import dev.cubentia.domain.tutor.TwoLookMastery
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.time.Instant
import dev.cubentia.domain.text.Text as ContentText

/**
 * The Lesson task flow (FR-5, FR-6): a top bar with close over the stage and the [LessonPanel],
 * stacked when compact and side by side from medium width. Opening it starts [entry]'s Lesson in
 * [host] unless the session already holds it, so a configuration change never restarts it. System
 * back and the close button call [onClose] at once; so does Next once the Objective is met.
 *
 * The screen decides nothing about teaching: every reveal, Notice, feedback and Next flag comes from
 * the session's [TutorDecision]. The switcher offers only [modes] (the shell drops a mode whose
 * feature flag is off). [planRecovery] runs a requested Guided recovery's search (tests inject one).
 * [adaptiveAssistance] is the `ADAPTIVE_ASSISTANCE` flag level the Lesson starts with: off, the Hint Ladder
 * is fixed and no Assistance line shows; BETA adds the beta label to the Assistance line (AD-18).
 * [cameraCheck] no longer selects copy: the camera first-solve copy and every Quick Check entry follow [quickCheck], the wired
 * camera check action (Story 10.7); it stays for source compatibility.
 * [testMe] is the `TEST_ME` flag level: at BETA, the *Test me* segment carries the beta label and choosing it shows its note (AD-18).
 */
@Composable
fun LessonScreen(
    host: SessionHost,
    entry: CatalogEntry,
    strings: ContentStrings,
    modes: List<TeachingMode>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    planRecovery: PlanRecovery = remember { PlanRecovery() },
    adaptiveAssistance: FlagLevel = FlagLevel.OFF,
    cameraCheck: Boolean = false,
    quickCheck: QuickCheckCapture? = null,
    testMe: FlagLevel = FlagLevel.OFF,
    onPracticeNewScramble: () -> Unit = onClose,
    twoLookPractice: Boolean = false,
    twoLookStages: List<Stage> = emptyList(),
    twoLookAlgorithms: List<List<Move>> = emptyList(),
    isPractice: Boolean = false,
    stages: List<Stage> = emptyList(),
    onNextStage: ((StageId) -> Unit)? = null,
    isSkipCheck: Boolean = false,
    skipCheckInstruction: String? = null,
    onSkipCheckPassed: (() -> Unit)? = null,
    isTwoLook: Boolean = false,
    recognition: RecognitionDiagram? = null,
    offerAlgorithms: List<AlgorithmId> = emptyList(),
    onAddToLearning: suspend () -> Boolean = { true },
) {
    val preferenceStore = LocalPreferenceStore.current
    val lesson = entry.lesson
    val session by host.state.collectAsState()
    val attemptRecords by host.attemptRecords.collectAsState()
    val progressEvents by host.progressEvents.collectAsState()
    var initialCompleted by rememberSaveable(lesson.id.value) { mutableStateOf<Boolean?>(null) }
    var initialMastered by rememberSaveable(lesson.id.value) { mutableStateOf<Boolean?>(null) }
    var initialTwoLookMastered by rememberSaveable(lesson.id.value, lesson.entryState) { mutableStateOf<Boolean?>(null) }
    val twoLookProgress =
        TwoLookMastery.evaluate(
            twoLookStages,
            attemptRecords,
            progressEvents,
            entry.tutorConfig.twoLookSolvesRequired,
        )
    var milestoneDismissed by rememberSaveable(lesson.id.value, lesson.entryState) { mutableStateOf(false) }

    val isPhysical = session.syncState != SyncState.VIRTUAL
    val isEndOfStage6 = lesson.isCourseFinale

    val currentEpochAttempts =
        remember(attemptRecords, progressEvents) {
            Mastery.currentEpochAttempts(attemptRecords, progressEvents)
        }
    val masteryProgress =
        remember(entry.stage, currentEpochAttempts, entry.tutorConfig.mastery) {
            Mastery.evaluate(entry.stage, currentEpochAttempts, entry.tutorConfig.mastery)
        }
    val isMasteryMilestone =
        !isTwoLook && !twoLookPractice && !isPhysical &&
            initialMastered == false &&
            !milestoneDismissed &&
            session.lesson?.id == lesson.id &&
            (session.decision?.satisfied == true || session.objectiveMet) &&
            masteryProgress.isMastered

    val isFirstSolveMilestone =
        isEndOfStage6 &&
            initialCompleted == false &&
            !milestoneDismissed &&
            session.lesson?.id == lesson.id &&
            if (isPhysical) {
                session.physicalSolveConfirmed
            } else {
                session.decision?.satisfied == true && !session.physicalSolveUnconfirmed
            }

    val isTwoLookMilestone =
        (twoLookPractice || isTwoLook) && initialTwoLookMastered == false && twoLookProgress.mastered && !milestoneDismissed &&
            session.lesson?.id == lesson.id &&
            session.objectiveMet &&
            (!twoLookPractice || if (isPhysical) session.physicalSolveConfirmed else !session.physicalSolveUnconfirmed)
    val showMilestone = isFirstSolveMilestone || isMasteryMilestone || isTwoLookMilestone

    BackHandler(onBack = {
        if (showMilestone) {
            milestoneDismissed = true
            onClose()
        } else {
            onClose()
        }
    })
    LaunchedEffect(lesson.id, lesson.entryState) {
        host.awaitRestored()
        preferenceStore.awaitLoaded()
        if (initialTwoLookMastered == null) {
            initialTwoLookMastered =
                TwoLookMastery
                    .evaluate(
                        twoLookStages,
                        host.attemptRecords.value,
                        host.progressEvents.value,
                        entry.tutorConfig.twoLookSolvesRequired,
                    ).mastered
        }
        if (initialCompleted == null) {
            val epochEvents = StageProgress.currentEpochEvents(host.progressEvents.value)
            initialCompleted = epochEvents.any { it is ProgressEvent.LessonCompleted && it.lessonId == lesson.id }
        }
        if (initialMastered == null) {
            val epochAttempts = Mastery.currentEpochAttempts(host.attemptRecords.value, host.progressEvents.value)
            initialMastered = Mastery.evaluate(entry.stage, epochAttempts, entry.tutorConfig.mastery).isMastered
        }
        val practicing = !isTwoLook && (isPractice || isSkipCheck)
        val shouldStart =
            if (practicing) {
                host.state.value.lesson
                    ?.id != lesson.id || host.state.value.lesson
                    ?.entryState != lesson.entryState
            } else {
                host.state.value.lesson
                    ?.id != lesson.id ||
                    host.state.value.kind != if (isTwoLook) SessionKind.TWO_LOOK else SessionKind.LESSON
            }
        if (shouldStart) {
            if (practicing) {
                host.dispatch {
                    SessionEvent.PracticeStarted(
                        lesson,
                        entry.tutorConfig,
                        it,
                        twoLookAlgorithms = if (twoLookPractice) twoLookAlgorithms else emptyList(),
                    )
                }
            } else {
                host.dispatch {
                    SessionEvent.LessonStarted(
                        lesson,
                        entry.tutorConfig,
                        it,
                        adaptiveAssistance != FlagLevel.OFF,
                        preferenceStore.preferences.value.lastTeachingMode
                            .takeIf { it in modes } ?: TeachingMode.DEFAULT,
                        kind = if (isTwoLook) SessionKind.TWO_LOOK else SessionKind.LESSON,
                    )
                }
            }
        }
    }
    val scope = rememberCoroutineScope()
    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(CubentiaTheme.tokens.surfaceBase)
                    .safeDrawingPadding()
                    .testTag("lesson"),
        ) {
            LessonTopBar(
                title = strings.resolve(entry.stage.title),
                strings = strings,
                // The skip-ahead check is passed only on the virtual cube.
                showPhysicalMode = !isSkipCheck,
                isPhysical = isPhysical,
                onPhysicalToggle = { enabled ->
                    scope.launch {
                        host.dispatch {
                            SessionEvent.ModeSwitched(if (enabled) CubeMode.PHYSICAL else CubeMode.VIRTUAL, it)
                        }
                    }
                },
                onClose = onClose,
            )
            session.restoreNote?.let { note ->
                Text(
                    text = strings.resolve(note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = CubentiaTheme.tokens.inkSecondary,
                    modifier =
                        Modifier
                            .padding(horizontal = Spacing.s4, vertical = Spacing.s2)
                            .semantics { liveRegion = LiveRegionMode.Polite }
                            .testTag("lesson:restoreNote"),
                )
            }
            if (skipCheckInstruction != null) {
                Text(
                    text = skipCheckInstruction,
                    style = MaterialTheme.typography.bodyMedium,
                    color = CubentiaTheme.tokens.inkSecondary,
                    modifier =
                        Modifier
                            .padding(horizontal = Spacing.s4, vertical = Spacing.s2)
                            .testTag("lesson:skipCheckInstruction"),
                )
            }
            val decision = session.decision
            val demonstration = remember(lesson) { (Demonstration.of(lesson) as? DemonstrationResult.Ready)?.demonstration }
            if (session.lesson?.id == lesson.id && decision != null && demonstration != null) {
                LessonBody(
                    host,
                    session,
                    decision,
                    lesson,
                    demonstration,
                    strings,
                    modes,
                    onClose,
                    adaptiveAssistance == FlagLevel.BETA,
                    camera = quickCheck != null,
                    quickCheck = quickCheck,
                    testMeBeta = testMe == FlagLevel.BETA,
                    recognition = recognition,
                    offerAlgorithms = offerAlgorithms,
                    onAddToLearning = onAddToLearning,
                    twoLookResult =
                        if (
                            twoLookPractice &&
                            session.objectiveMet &&
                            (if (isPhysical) session.physicalSolveConfirmed else !session.physicalSolveUnconfirmed)
                        ) {
                            val errors = remember(session.history, session.twoLookAlgorithms) { session.twoLookErrors }
                            val qualified = session.hintsUsed == 0 && errors == 0
                            strings.resolve(
                                TextKey(if (qualified) "msg.lesson.two-look.qualified" else "msg.lesson.two-look.not-qualified"),
                            )
                        } else {
                            null
                        },
                    isPractice = isPractice,
                    isSkipCheck = isSkipCheck,
                    onSkipCheckPassed = onSkipCheckPassed,
                    onYesItsSolved = {
                        scope.launch {
                            host.dispatch { SessionEvent.PhysicalSolveConfirmed(it) }
                            if (initialCompleted == true) {
                                onClose()
                            }
                        }
                    },
                )
            }
        }
        if (showMilestone) {
            val stageIndex = stages.indexOfFirst { it.id == entry.stage.id }
            val nextStage = if (stageIndex >= 0 && stageIndex < stages.size - 1) stages[stageIndex + 1] else null

            val headline =
                if (isTwoLookMilestone) {
                    strings.resolve(TextKey("msg.milestone.two-look-mastered"))
                } else if (isFirstSolveMilestone) {
                    strings.resolve(TextKey("msg.milestone.first-solve"))
                } else {
                    strings.resolve(
                        ContentText(
                            "msg.milestone.stage-mastered",
                            mapOf("stage" to strings.resolve(entry.stage.title)),
                        ),
                    )
                }

            val offerNextStage =
                if (isMasteryMilestone && nextStage != null && onNextStage != null) {
                    {
                        milestoneDismissed = true
                        onNextStage(nextStage.id)
                    }
                } else {
                    null
                }

            val nextStageLabel =
                if (isMasteryMilestone && nextStage != null) {
                    strings.resolve(nextStage.title)
                } else {
                    null
                }

            FirstSolveMilestone(
                headline = headline,
                onPracticeNewScramble = {
                    milestoneDismissed = true
                    onPracticeNewScramble()
                },
                onContinue = {
                    milestoneDismissed = true
                    onClose()
                },
                nextStageLabel = nextStageLabel,
                onNextStage = offerNextStage,
            )
        }
        GuidedRecoveryRunner(host, planRecovery)
    }
}

@Composable
private fun LessonTopBar(
    title: String,
    strings: ContentStrings,
    showPhysicalMode: Boolean,
    isPhysical: Boolean,
    onPhysicalToggle: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val tokens = CubentiaTheme.tokens
    // Close + title and the physical-mode toggle sit on one line at the ends of the bar; when large
    // type leaves no room, the toggle wraps below instead of squeezing the title (UX-DR: 200% type).
    FlowRow(
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = TOP_BAR_HEIGHT)
                .padding(horizontal = Spacing.s1)
                .testTag("lesson:topBar"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onClose,
                colors = IconButtonDefaults.iconButtonColors(contentColor = tokens.inkPrimary),
                modifier = Modifier.size(Spacing.touchMin).testTag("lesson:close"),
            ) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.lesson_close))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = tokens.inkPrimary,
                modifier = Modifier.padding(start = Spacing.s2).semantics { heading() },
            )
        }
        if (showPhysicalMode) {
            PhysicalModeSwitch(
                label = strings.resolve(ContentText("msg.physical.mode")),
                checked = isPhysical,
                onCheckedChange = onPhysicalToggle,
                modifier = Modifier.testTag("lesson:physicalModeSwitch"),
            )
        }
    }
}

@Composable
private fun LessonBody(
    host: SessionHost,
    session: SessionState,
    decision: TutorDecision,
    lesson: Lesson,
    demonstration: Demonstration,
    strings: ContentStrings,
    modes: List<TeachingMode>,
    onClose: () -> Unit,
    beta: Boolean,
    camera: Boolean,
    quickCheck: QuickCheckCapture? = null,
    testMeBeta: Boolean = false,
    recognition: RecognitionDiagram? = null,
    offerAlgorithms: List<AlgorithmId> = emptyList(),
    onAddToLearning: suspend () -> Boolean = { true },
    twoLookResult: String? = null,
    isPractice: Boolean = false,
    isSkipCheck: Boolean = false,
    onSkipCheckPassed: (() -> Unit)? = null,
    onYesItsSolved: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val isPhysical = session.syncState != SyncState.VIRTUAL
    var showManualEditor by rememberSaveable { mutableStateOf(false) }
    var showMoveKeyBar by rememberSaveable(isPhysical) { mutableStateOf(!isPhysical) }
    var mismatchRung by rememberSaveable { mutableIntStateOf(if (quickCheck != null) 0 else 1) }

    // The last physical Undo's instruction; presentation only, so it is cleared by the next send.
    var physicalInstruction by rememberSaveable(lesson.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(isPhysical) {
        showMoveKeyBar = !isPhysical
    }

    LaunchedEffect(session.syncState) {
        if (session.syncState != SyncState.PHYSICAL_MISMATCH) {
            mismatchRung = if (quickCheck != null) 0 else 1
            if (isPhysical) showMoveKeyBar = false
        }
        if (session.syncState == SyncState.VIRTUAL || session.syncState == SyncState.PHYSICAL_AWAITING_CONFIRM) {
            physicalInstruction = null
        }
    }

    // GH #354: Back leaves the overlay editor at once until a sticker is changed, then asks before discarding.
    var manualEdited by rememberSaveable { mutableStateOf(false) }
    var confirmManualDiscard by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showManualEditor) {
        if (!showManualEditor) {
            manualEdited = false
            confirmManualDiscard = false
        }
    }
    BackHandler(enabled = showManualEditor) {
        if (manualEdited) confirmManualDiscard = true else showManualEditor = false
    }

    val reduceMotion = rememberReduceMotion()
    val player = rememberDemonstrationPlayerState(demonstration, reduceMotion)
    // The session's net, drawn from the current Cube State whenever the Lesson screen (re)enters.
    val renderer =
        remember(lesson.id) {
            Cube3DRenderer(
                host.state.value.virtual
                    .toFacelets(),
            )
        }
    // The running net demonstration (Show me how, or the Hint Ladder's top rung), if any. Any session
    // interaction stops it first and puts the session's own state back on the net, so no obsolete
    // demonstration frame is ever drawn.
    var playingMove by remember(lesson.id) { mutableStateOf<Move?>(null) }
    val onPlayingMove: (Move?) -> Unit = { playingMove = it }
    // The Cube State the running demonstration shows on the net, so its summary describes that cube.
    var playingState by remember(lesson.id) { mutableStateOf<CubeState?>(null) }
    val onPlayingState: (CubeState?) -> Unit = { playingState = it }
    val reorientation = remember(lesson.id) { mutableStateOf<Job?>(null) }
    val stopReorientation: () -> Unit = {
        playingMove = null
        playingState = null
        reorientation.value?.let { job ->
            reorientation.value = null
            if (job.isActive) {
                job.cancel()
                val now = host.state.value
                renderer.submit(listOf(PresentationItem.Snap(now.revision, now.virtual.toFacelets())))
            }
        }
    }
    // A transition dispatched outside this screen (the Confirm card's Scan it result, AD-4) carries no
    // presentation here: once this screen's own presentations have drained, snap the net to the
    // session's Cube State if it still shows another one.
    LaunchedEffect(session.revision) {
        withFrameNanos {}
        withFrameNanos {}
        val now = host.state.value
        val target = now.virtual.toFacelets()
        if (renderer.oldestLiveRevision == null && reorientation.value?.isActive != true && renderer.renderedFacelets() != target) {
            renderer.submit(listOf(PresentationItem.Snap(now.revision, target)))
        }
    }
    // Adaptive assistance's demonstrate level shows the turn (FR-13): when a step escalates to it, the
    // step's Moves play once on the net like the Hint Ladder's top rung, as the running demonstration,
    // so any session interaction stops it. The session records the step as its demonstration is started
    // (StepDemonstrated), so reopening the screen or restoring the process does not replay it, not even an
    // interrupted one; a new Lesson re-arms it.
    val escalated = session.assistance == AssistanceLevel.DEMONSTRATE
    val shownStep = session.stepIndex
    LaunchedEffect(escalated, shownStep) {
        if (escalated && shownStep !in host.state.value.demonstratedSteps) {
            stopReorientation()
            reorientation.value =
                scope.launch { demonstrateStep(host, renderer, demonstration, shownStep, reduceMotion, onPlayingMove, onPlayingState) }
            host.dispatch { SessionEvent.StepDemonstrated(shownStep, it) }
        }
    }
    val sendThen: ((Instant) -> SessionEvent, (List<Presentation>) -> Unit) -> Unit = { event, reduced ->
        stopReorientation()
        physicalInstruction = null
        scope.launch {
            val presentation = host.dispatch(event).presentation
            reduced(presentation)
            renderer.submit(presentation.toItems())
            presentation.filterIsInstance<Presentation.Instruct>().lastOrNull()?.let {
                // Compose the cleared value first, or a repeated instruction is no change to the live region.
                withFrameNanos {}
                physicalInstruction = strings.resolve(it.text)
            }
        }
    }
    val send: ((Instant) -> SessionEvent) -> Unit = { event -> sendThen(event) {} }
    val pulse = if (isPhysical) 0f else rememberObjectivePulse(decision.satisfied, reduceMotion)
    val mode = session.teachingMode
    val stepMove =
        (session.guidedRecovery as? GuidedRecovery.Planned)?.moves?.firstOrNull()
            ?: Tutor.nextMove(lesson, session.pathEntry, session.virtual)
            ?: demonstration.steps
                .getOrNull(session.stepIndex)
                ?.moves
                ?.firstOrNull()

    val step = stepCard(mode, session, decision, lesson, demonstration, player, strings, beta, camera, isPractice || isSkipCheck)
    // Story 14.3: a Lesson (incl. a 2-look Lesson) offers Quick Check at every step; practice keeps Story 10.7's gate.
    val quickCheckEveryStep = session.kind?.isTaught == true
    val quickCheckBoundary = decision.advance || session.objectiveMet
    val quickCheckRetryPending = session.quickCheckRetry != null
    // PRACTICE keeps Story 10.7's visibility gate, which has no after-mismatch term.
    val quickCheckOffered =
        quickCheckSuggested(session.syncState, afterMismatch = false, retryPending = quickCheckRetryPending, boundary = quickCheckBoundary)
    val offerQuickCheckButton = quickCheckEveryStep || quickCheckOffered
    // A held result keeps the slot, and so its card, even once the practice gate closes (GH #503).
    val offerQuickCheckSlot = offerQuickCheckButton || session.quickCheck != null
    val quickCheckCardShown =
        quickCheck != null && offerQuickCheckSlot && session.quickCheck != null &&
            when (session.syncState) {
                SyncState.PHYSICAL_PREDICTED, SyncState.PHYSICAL_VERIFIED -> true
                SyncState.PHYSICAL_MISMATCH -> mismatchRung == 0
                else -> false
            }
    // #298: after a mismatch the highlight lasts until the next *Done*.
    val quickCheckSuggestion = rememberQuickCheckSuggestion(session.syncState, lesson.id)
    // A *Done* or Move key confirm. Only an applied one returns presentation: one the reducer ignores keeps the highlight
    // (GH #501).
    val confirmMove: (Move) -> Unit = { move ->
        sendThen({ SessionEvent.PhysicalConfirmed(move, it) }) { if (it.isNotEmpty()) quickCheckSuggestion.done() }
    }
    val panel: @Composable (Modifier) -> Unit = { panelModifier ->
        LessonPanel(
            objective = strings.resolve(lesson.objective),
            recognition = recognition,
            offerAlgorithms = offerAlgorithms,
            offerKey = lesson.id.value,
            onAddToLearning = onAddToLearning,
            strings = strings,
            step = step,
            twoLookResult = twoLookResult,
            modes = if (isPractice || isSkipCheck || session.kind == SessionKind.PRACTICE) emptyList() else modes,
            mode = mode,
            testMeBeta = testMeBeta,
            onModeChange = { chosen -> if (chosen != mode) send { SessionEvent.TeachingModeChanged(chosen, it) } },
            onShowMove = { send(SessionEvent::RevealRequested) },
            hintRung = session.shownRung.ordinal,
            hintTop = session.assistance.top,
            hintEnabled = !isSkipCheck && HintLadder.canClimb(mode, session.shownRung, decision.advance, session.assistance.top),
            onHint = {
                stopReorientation()
                reorientation.value =
                    scope.launch { climbHintLadder(host, renderer, demonstration, reduceMotion, onPlayingMove, onPlayingState) }
            },
            nextEnabled = decision.advance || (isPhysical && (decision.satisfied || session.objectiveMet)),
            onNext = {
                if (isPhysical) showMoveKeyBar = false
                if (decision.satisfied || (isPhysical && session.objectiveMet)) {
                    if (isSkipCheck && onSkipCheckPassed != null) {
                        onSkipCheckPassed()
                    } else if (isPhysical && session.objectiveMet) {
                        // *Next* answers "If your cube matches the picture, this step is done."
                        scope.launch {
                            host.dispatch { SessionEvent.PhysicalSolveConfirmed(it) }
                            onClose()
                        }
                    } else {
                        onClose()
                    }
                } else {
                    send(SessionEvent::StepAdvanced)
                }
            },
            modifier = panelModifier,
            onRecovery = { offer ->
                when (offer) {
                    RecoveryOffer.UNDO -> send(SessionEvent::Undo)

                    RecoveryOffer.TRY_AGAIN -> send(SessionEvent::RetryRequested)

                    RecoveryOffer.GUIDE_ME_BACK -> send(SessionEvent::GuidedRecoveryRequested)

                    // Show me how and re-entry have their own controls.
                    RecoveryOffer.SHOW_ME_HOW, RecoveryOffer.RE_ENTER -> Unit
                }
            },
            onUsualHelp = { send(SessionEvent::UsualHelpRequested) },
            onShowMeHow = { rotations ->
                stopReorientation()
                reorientation.value =
                    scope.launch {
                        demonstrateOnNet(host, renderer, host.state.value.virtual, rotations, reduceMotion, onPlayingMove, onPlayingState)
                    }
            },
            isPhysical = isPhysical,
            syncState = session.syncState,
            onConfirmMatches = { send { SessionEvent.PhysicalConfirmed(null, it) } },
            onConfirmEnter = { showManualEditor = true },
            onDone = {
                showMoveKeyBar = false
                stepMove?.let(confirmMove)
            },
            onDidSomethingElse = { showMoveKeyBar = true },
            onMismatchReported = { send { SessionEvent.MismatchReported(it) } },
            onMatchesAfterAll = {
                showMoveKeyBar = false
                send { SessionEvent.PhysicalConfirmed(null, it) }
            },
            mismatchRung = mismatchRung,
            onMismatchRungChange = { mismatchRung = it },
            onConfirmScan =
                quickCheck?.let { capture ->
                    {
                        capture.start(
                            Effect.QuickCheck(
                                -1,
                                session.revision,
                                Face.entries
                                    .toSet(),
                                true,
                            ),
                        )
                    }
                },
            quickCheck =
                if (quickCheck != null && offerQuickCheckSlot) {
                    {
                        fun request(full: Boolean) {
                            scope.launch {
                                if (host.state.value.pendingQuickCheck != null) return@launch
                                host
                                    .dispatch { SessionEvent.QuickCheckRequested(at = it, fullScan = full) }
                                    .effects
                                    .filterIsInstance<Effect.QuickCheck>()
                                    .forEach(quickCheck::start)
                            }
                        }
                        session.quickCheckRetry?.let { Text(strings.resolve(it), modifier = Modifier.testTag("quickCheck:retry")) }
                        // A capture is awaited: another request would be ignored, so the controls show that (GH #503).
                        val idle = session.pendingQuickCheck == null
                        // A Lesson offers it at every step (Story 14.3), highlighted only at the suggested points;
                        // a practice session keeps Story 10.7's gate with the plain icon.
                        if (offerQuickCheckButton) {
                            QuickCheckButton(
                                highlighted =
                                    quickCheckEveryStep &&
                                        quickCheckSuggestion.suggested(session.syncState, quickCheckRetryPending, quickCheckBoundary),
                                label = strings.resolve(ContentText("btn.physical.quick-check")),
                                onClick = { request(false) },
                                modifier = Modifier.testTag("lesson:quickCheck"),
                                enabled = idle,
                            )
                        }
                        QuickCheckResultCard(
                            session,
                            strings,
                            actions =
                                buildList {
                                    if (session.offersFullScan) {
                                        add(
                                            QuickCheckResultAction(
                                                ContentText("btn.physical.scan-all-faces"),
                                                "mismatch:scanAll",
                                                enabled = idle,
                                            ) { request(true) },
                                        )
                                    }
                                    if (session.canAdoptObserved) {
                                        add(
                                            QuickCheckResultAction(ContentText("btn.physical.use-my-cube"), "mismatch:adopt") {
                                                send { SessionEvent.AdoptObserved(it) }
                                            },
                                        )
                                    }
                                },
                        )
                    }
                } else {
                    null
                },
            isEndOfStage6 =
                lesson.isCourseFinale ||
                    (
                        session.kind == SessionKind.PRACTICE && session.twoLookAlgorithms.isNotEmpty() &&
                            (session.syncState == SyncState.PHYSICAL_PREDICTED || session.syncState == SyncState.PHYSICAL_VERIFIED) &&
                            session.objectiveMet && !session.physicalSolveConfirmed
                    ),
            onYesItsSolved = onYesItsSolved,
        )
    }
    val stage: @Composable (Modifier, Boolean) -> Unit = { stageModifier, compactVirtual ->
        Box(stageModifier.testTag("lesson:stage")) {
            val isMismatch = session.syncState == SyncState.PHYSICAL_MISMATCH
            val onMoveKey: (Move) -> Unit = { move ->
                if (isPhysical) {
                    showMoveKeyBar = false
                    confirmMove(move)
                } else {
                    send { SessionEvent.MoveCommitted(MoveIntent(move).move, it) }
                }
            }
            when (mode) {
                TeachingMode.SHOW_ME -> {
                    // The Demonstration's shown state, summarized against the Lesson's Objective like the Learner stage.
                    val shown = demonstration.start.apply(demonstration.moves.take(player.position))
                    Column(Modifier.fillMaxSize()) {
                        DemonstrationPlayer(
                            player,
                            strings,
                            Modifier.fillMaxWidth().weight(1f).padding(Spacing.s2),
                            summary = cubeSummary(shown, lesson, strings),
                            certainty = decision.certainty,
                        )
                        // Rung 1 asks which turn the Learner made, so its keys are here in every Teaching Mode.
                        if (isMismatch && mismatchRung == 1) {
                            MoveKeyBar(
                                onMove = onMoveKey,
                                onShowName = {},
                                modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.s2),
                            )
                        }
                    }
                }

                TeachingMode.GUIDE_ME, TeachingMode.TEST_ME, TeachingMode.LET_ME_TRY -> {
                    val focus = demonstration.steps.getOrNull(session.stepIndex)?.focus
                    // Adaptive assistance outlines the target from its explain level (FR-13).
                    val hinted = session.shownRung >= HintRung.TARGET || session.assistance >= AssistanceLevel.EXPLAIN
                    val hintTarget =
                        remember(
                            lesson,
                            session.stepIndex,
                            hinted,
                        ) { if (hinted) HintLadder.highlight(lesson, session.stepIndex) else emptySet() }
                    // Dimming and the target outline guide in Guide me (the Hint Ladder's target from
                    // rung 2); the other Learner modes outline the Hint Ladder's target from rung 2
                    // (everything lit), else light the target just for the Objective-met pulse. A
                    // shown Diagnosis outlines the pieces it disturbed first (UX-DR28: violet outline only),
                    // and a ready Guided recovery's preserved pieces before that (UX-DR11).
                    val disturbed = decision.diagnosis?.disturbed.orEmpty()
                    val planned = (session.guidedRecovery as? GuidedRecovery.Planned)?.pieces.orEmpty()
                    val emphasis =
                        when {
                            decision.recovery is Recovery.Ready && planned.isNotEmpty() -> {
                                NetEmphasis(lit = ALL_PIECES, highlighted = planned, pulse = pulse)
                            }

                            disturbed.isNotEmpty() -> {
                                NetEmphasis(lit = ALL_PIECES, highlighted = disturbed, pulse = pulse)
                            }

                            focus == null -> {
                                null
                            }

                            mode == TeachingMode.GUIDE_ME -> {
                                NetEmphasis(lit = focus.lit, highlighted = if (hinted) hintTarget else focus.target, pulse = pulse)
                            }

                            hinted -> {
                                NetEmphasis(lit = ALL_PIECES, highlighted = hintTarget, pulse = pulse)
                            }

                            pulse > 0f -> {
                                NetEmphasis(lit = ALL_PIECES, highlighted = focus.target, pulse = pulse)
                            }

                            else -> {
                                null
                            }
                        }
                    LearnerStage(
                        compactVirtual = compactVirtual,
                        host = host,
                        session = session,
                        renderer = renderer,
                        camera = quickCheck != null,
                        certainty = decision.certainty,
                        quickCheckCardShown = quickCheckCardShown,
                        // A running demonstration's shown cube, so the summary agrees with Read faces and Solved.
                        summary = cubeSummary(playingState ?: session.virtual, lesson, strings),
                        emphasis = emphasis,
                        arrow =
                            playingMove
                                ?: if (session.shownRung >= HintRung.TARGET &&
                                    !decision.advance
                                ) {
                                    Tutor.nextMove(lesson, session.pathEntry, session.virtual)
                                } else {
                                    null
                                },
                        reduceMotion = reduceMotion,
                        strings = strings,
                        send = send,
                        showMoveKeyBar = if (isMismatch) mismatchRung == 1 else (!isPhysical || showMoveKeyBar),
                        onDragStart = stopReorientation,
                        onMove = onMoveKey,
                    )
                }
            }
        }
    }

    if (isPhysical) {
        // Stays composed while empty: a live region announces changes, and its initial insertion is silent.
        Text(
            text = physicalInstruction.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = CubentiaTheme.tokens.inkPrimary,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.s4)
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .testTag("lesson:physicalInstruction"),
        )
    }

    val stageColor = CubentiaTheme.tokens.surfaceStage
    val stageShape = MaterialTheme.shapes.large

    fun Modifier.stageSurface(): Modifier = padding(Spacing.s2).background(stageColor, stageShape)

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = maxWidth
        val height = maxHeight
        val widthClass = WindowWidthClass.of(width.value)
        val compactVirtual = widthClass == WindowWidthClass.COMPACT && session.syncState == SyncState.VIRTUAL
        SideEffect { renderer.fovDegrees = if (compactVirtual) COMPACT_VIRTUAL_FOV else 38.0 }
        when (widthClass) {
            WindowWidthClass.COMPACT -> {
                // The stage's own height (inside its gutter) is at least COMPACT_STAGE_MIN.
                val stageHeight = min(max(height * COMPACT_STAGE_FRACTION, COMPACT_STAGE_MIN + Spacing.s2 * 2), height)
                Column(Modifier.fillMaxSize()) {
                    stage(Modifier.fillMaxWidth().height(stageHeight).stageSurface(), compactVirtual)
                    panel(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()))
                }
            }

            WindowWidthClass.MEDIUM, WindowWidthClass.EXPANDED -> {
                val expanded = widthClass == WindowWidthClass.EXPANDED
                Row(Modifier.fillMaxSize()) {
                    stage(Modifier.fillMaxHeight().width(width * WIDE_STAGE_FRACTION).stageSurface(), compactVirtual)
                    panel(
                        Modifier
                            .weight(1f, fill = false)
                            .then(if (expanded) Modifier.widthIn(max = EXPANDED_PANEL_MAX) else Modifier)
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                    )
                }
            }
        }
        if (showManualEditor) {
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(CubentiaTheme.tokens.surfaceBase)
                        .safeDrawingPadding()
                        .testTag("lesson:manualEditor"),
            ) {
                // Captured once per opening, so the baseline cannot move while the overlay is open.
                val opened = remember { session.expected.toFacelets() }
                ManualCubeEditor(
                    strings = strings,
                    initial = opened,
                    fresh = false,
                    onAccept = { state ->
                        showManualEditor = false
                        send { SessionEvent.EditorEntered(state, it) }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onChange = { facelets, _ -> manualEdited = editedFrom(opened, facelets) },
                )
            }
            if (confirmManualDiscard) {
                EditorDiscardDialog(
                    strings,
                    "lesson:manualEditor:discard",
                    onDiscard = {
                        showManualEditor = false
                        manualEdited = false
                        confirmManualDiscard = false
                    },
                    onKeep = { confirmManualDiscard = false },
                )
            }
        }
    }
}

/** The course's last Lesson, whose solve is the first-solve milestone; the one place its id is named. */
private val Lesson.isCourseFinale: Boolean get() = id.value == "lesson-06-03"

/** What TalkBack reads for a Lesson cube in [state]: its Objective progress, or null when there is none to tell. */
private fun cubeSummary(
    state: CubeState,
    lesson: Lesson,
    strings: ContentStrings,
): String? =
    CubeSummary
        .of(state, lesson.completion)
        .takeIf { it.isNotEmpty() }
        ?.joinToString("; ") { strings.resolve(it) }

/**
 * Physical-cube Mode's Objective-met copy, or null in Virtual Mode. Stage 6's last Lesson asks for
 * the first-solve confirmation: the camera variant only when [camera] is enabled with a camera check action, else
 * the camera-free "compare it with the picture" copy.
 */
private fun physicalObjectiveMetCopy(
    session: SessionState,
    lesson: Lesson,
    strings: ContentStrings,
    camera: Boolean,
): String? {
    if (session.syncState == SyncState.VIRTUAL) return null
    val key =
        when {
            !lesson.isCourseFinale -> "msg.physical.objective-met"
            camera -> "msg.physical.first-solve-prompt-camera"
            else -> "msg.physical.first-solve-prompt"
        }
    return strings.resolve(TextKey(key))
}

/**
 * The step card's content for [mode]: Show me follows the Demonstration's focused step; Guide me,
 * Test me and Let me try follow the session's step, with its Hint Ladder line at the shown rung and
 * the Assistance line, and only Guide me offers "Show the Move".
 */
private fun stepCard(
    mode: TeachingMode,
    session: SessionState,
    decision: TutorDecision,
    lesson: Lesson,
    demonstration: Demonstration,
    player: DemonstrationPlayerState,
    strings: ContentStrings,
    beta: Boolean,
    camera: Boolean,
    isPractice: Boolean = false,
): StepCardContent {
    if (isPractice || session.kind == SessionKind.PRACTICE) {
        return StepCardContent(
            number = 1,
            count = 1,
            goal = strings.resolve(lesson.objective),
            keep = "",
            watch = "",
            notice = null,
            moves = null,
            objectiveMet = decision.satisfied || (session.syncState != SyncState.VIRTUAL && session.objectiveMet),
            feedback = null,
            diagnosis = null,
            recoveryPrompt = null,
            showMeHow = null,
            showMeHowLabel = "",
            feedbackMove = session.revision,
            showMoveControl = false,
            hint =
                when (session.shownRung) {
                    HintRung.NONE -> {
                        null
                    }

                    HintRung.CLUE -> {
                        strings.resolve(HintLadder.clue(lesson, 0))
                    }

                    HintRung.TARGET -> {
                        strings.resolve(
                            dev.cubentia.domain.text
                                .Text("msg.practice.hint.target"),
                        )
                    }

                    HintRung.DEMONSTRATION -> {
                        null
                    }
                },
            recoveryActions = emptyList(),
            guidedRecovery = null,
            assistance = null,
            isPractice = true,
            isPhysical = session.syncState != SyncState.VIRTUAL,
            objectiveMetCopy = physicalObjectiveMetCopy(session, lesson, strings, camera),
            isEndOfStage6 = lesson.isCourseFinale,
        )
    }
    val index: Int
    val notice: Boolean
    val moves: List<Move>?
    var offPath = false
    when (mode) {
        TeachingMode.SHOW_ME -> {
            index = demonstration.stepIndexAt(maxOf(player.position - 1, 0))
            val shown = demonstration.steps.getOrNull(index)
            notice = shown != null && player.position > 0 && player.position >= shown.firstMove + shown.moves.size
            moves = if (decision.reveal) shown?.moves.orEmpty() else null
        }

        TeachingMode.GUIDE_ME, TeachingMode.TEST_ME, TeachingMode.LET_ME_TRY -> {
            index = session.stepIndex.coerceIn(0, maxOf(lesson.steps.lastIndex, 0))
            notice = decision.advance
            // Adaptive assistance's guide level narrows the chips to the next authored Move (FR-13).
            val guiding = session.assistance == AssistanceLevel.GUIDE && session.noticeStep == null
            val guided = if (guiding) Tutor.nextMove(lesson, session.pathEntry, session.virtual) else null
            // Off the authored path there is no next Move to guide: no chips, and the Assistance line says to Undo back.
            offPath = guiding && guided == null && !decision.advance
            moves =
                when {
                    !decision.reveal || offPath -> {
                        null
                    }

                    guided != null -> {
                        listOf(guided)
                    }

                    else -> {
                        demonstration.steps
                            .getOrNull(index)
                            ?.moves
                            .orEmpty()
                    }
                }
        }
    }
    val step = lesson.steps.getOrNull(index)
    // The Learner's own last Move tells them nothing new, so it is never offered as the candidate.
    val ownMove = listOfNotNull(session.history.undoable)
    val diagnosisCandidate =
        decision.diagnosis
            ?.takeIf { it.certainty == Certainty.LIKELY }
            ?.candidates
            ?.firstOrNull { it.moves != ownMove }
            ?.moves
            ?.let { moves ->
                if (moves.isNotEmpty()) {
                    moves.joinToString(" ") { Notation.format(it) }
                } else {
                    null
                }
            }
    return StepCardContent(
        number = index + 1,
        count = lesson.steps.size,
        goal = step?.let { strings.resolve(it.goal) }.orEmpty(),
        keep = step?.let { strings.resolve(it.preserve) }.orEmpty(),
        watch = step?.let { strings.resolve(it.watch) }.orEmpty(),
        notice = if (notice) step?.let { strings.resolve(it.notice) } else null,
        moves = moves,
        objectiveMet = decision.satisfied || (session.syncState != SyncState.VIRTUAL && session.objectiveMet),
        feedback = decision.feedback?.text?.let { strings.resolve(it) },
        diagnosis = decision.diagnosis?.let { strings.resolve(it.explanation) },
        recoveryPrompt = decision.diagnosis?.let { strings.resolve(it.recoveryPath.prompt) },
        showMeHow =
            decision.diagnosis
                ?.takeIf { RecoveryOffer.SHOW_ME_HOW in it.recoveryPath.offers }
                ?.let { Tutor.reorient(session.virtual.orientation, session.pathEntry.orientation) },
        showMeHowLabel = strings.resolve(SHOW_ME_HOW_LABEL),
        feedbackMove = session.revision,
        showMoveControl = mode == TeachingMode.GUIDE_ME,
        // Off the path the target line's "The Moves are below." would point at chips that are not shown.
        hint =
            if (mode == TeachingMode.SHOW_ME || (offPath && session.shownRung == HintRung.TARGET)) {
                null
            } else {
                HintLadder.line(lesson, index, session.shownRung)?.let { strings.resolve(it) }
            },
        recoveryActions = recoveryActions(session, decision, strings),
        guidedRecovery = guidedRecoveryContent(session.guidedRecovery, strings),
        assistance = if (mode == TeachingMode.SHOW_ME) null else assistanceContent(session, strings, offPath, beta),
        isPhysical = session.syncState != SyncState.VIRTUAL,
        objectiveMetCopy = physicalObjectiveMetCopy(session, lesson, strings, camera),
        candidate = diagnosisCandidate,
        isEndOfStage6 = lesson.isCourseFinale,
    )
}

/**
 * The shown Diagnosis's Recovery Path offers that the recovery prompt draws as buttons, in the
 * order offered: *Undo* (while there is a Move to take back), *Guide me back* (while
 * [SessionState.canGuideBack]) and *Try again*. *Show me how* keeps its own control in the Diagnosis line.
 */
private fun recoveryActions(
    session: SessionState,
    decision: TutorDecision,
    strings: ContentStrings,
): List<RecoveryAction> =
    decision.diagnosis
        ?.recoveryPath
        ?.offers
        .orEmpty()
        .mapNotNull { offer ->
            when (offer) {
                RecoveryOffer.UNDO -> RecoveryAction(offer, strings.resolve(UNDO_LABEL), session.history.canUndo)
                RecoveryOffer.GUIDE_ME_BACK -> RecoveryAction(offer, strings.resolve(GUIDE_ME_BACK_LABEL), session.canGuideBack)
                RecoveryOffer.TRY_AGAIN -> RecoveryAction(offer, strings.resolve(TRY_AGAIN_LABEL), enabled = true)
                RecoveryOffer.SHOW_ME_HOW, RecoveryOffer.RE_ENTER -> null
            }
        }

/**
 * The Learner's stage in Guide me, Test me and Let me try: Undo / Redo / Reset over the session's
 * net (drawn with [emphasis]: the step's focus in Guide me, only the Objective-met pulse otherwise)
 * and the Move key bar; Reset asks through [ResetConfirmation] when steps would be lost.
 */
@Composable
private fun LearnerStage(
    compactVirtual: Boolean,
    host: SessionHost,
    session: SessionState,
    renderer: Cube3DRenderer,
    certainty: Certainty,
    quickCheckCardShown: Boolean,
    camera: Boolean = false,
    summary: String?,
    emphasis: NetEmphasis?,
    arrow: Move?,
    reduceMotion: Boolean,
    strings: ContentStrings,
    send: ((Instant) -> SessionEvent) -> Unit,
    showMoveKeyBar: Boolean = true,
    onDragStart: () -> Unit,
    onMove: (Move) -> Unit = {},
) {
    val tokens = CubentiaTheme.tokens
    var caption by remember { mutableStateOf<String?>(null) }
    StageColumn(
        compactVirtual = compactVirtual,
        header = {
            // The frame label (and chip) and the toolbar share one line; with large type the toolbar wraps
            // below instead of squeezing its 48dp buttons.
            FlowRow(itemVerticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                val isPhysical = session.syncState != SyncState.VIRTUAL
                FlowRow(
                    itemVerticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.s2),
                    modifier =
                        Modifier.semantics {
                            isTraversalGroup = true
                            traversalIndex = 0f
                        },
                ) {
                    FrameLabel(
                        strings,
                        certainty,
                        session.syncState,
                        verified = camera && session.hasVerifiedQuickCheckFrame,
                    )
                    val showHeaderChip =
                        session.syncState == SyncState.PHYSICAL_MISMATCH || session.syncState == SyncState.PHYSICAL_VERIFIED ||
                            (camera && session.quickCheck != null) || (isPhysical && session.lastDiagnosis != null)
                    if (showHeaderChip && !quickCheckCardShown) {
                        CertaintyChip(certainty)
                    }
                    ViewRotatedBadge(renderer, strings)
                }
                Row(
                    Modifier.weight(1f).semantics {
                        isTraversalGroup = true
                        traversalIndex = 3f
                    },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = caption.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.inkPrimary,
                        modifier =
                            Modifier
                                .weight(1f)
                                .padding(start = Spacing.s2)
                                .testTag("stage:caption")
                                .semantics {
                                    liveRegion = LiveRegionMode.Polite
                                },
                    )
                    ToolbarButton(R.drawable.ic_undo, R.string.toolbar_undo, "toolbar:undo", session.history.canUndo) {
                        caption = null
                        send(SessionEvent::Undo)
                    }
                    ToolbarButton(R.drawable.ic_redo, R.string.toolbar_redo, "toolbar:redo", session.history.canRedo && !isPhysical) {
                        caption = null
                        send(SessionEvent::Redo)
                    }
                    ToolbarButton(R.drawable.ic_reset, R.string.toolbar_reset, "toolbar:reset", canReset(session)) {
                        caption = null
                        send(SessionEvent::Reset)
                    }
                    ViewControls(renderer)
                }
            }
        },
        body = {
            Column {
                CubeAndKeys(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    cube = {
                        renderer.Content(
                            LocalRenderStyle.current,
                            Modifier.fillMaxSize().semantics {
                                isTraversalGroup = true
                                traversalIndex = 1f
                            },
                            onMoveIntent =
                                if (session.syncState == SyncState.VIRTUAL || showMoveKeyBar) {
                                    { intent ->
                                        caption = null
                                        onMove(intent.move)
                                    }
                                } else {
                                    null
                                },
                            onDragStart = onDragStart,
                            viewGestures = true,
                            strings = strings,
                            emphasis = emphasis,
                            arrow = arrow,
                            reduceMotion = reduceMotion,
                            summary = summary,
                        )
                    },
                    keys =
                        if (showMoveKeyBar) {
                            {
                                MoveKeyBar(
                                    onMove = { move ->
                                        caption = null
                                        onMove(move)
                                    },
                                    onShowName = { caption = it },
                                    modifier =
                                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).semantics {
                                            isTraversalGroup = true
                                            traversalIndex = 2f
                                        },
                                )
                            }
                        } else {
                            null
                        },
                )
                if (camera && session.syncState == SyncState.PHYSICAL_MISMATCH && session.observed != null) SeenStrip(session, strings)
            }
        },
    )
    ResetConfirmation(host = host, resolve = strings::resolve, onTransition = { renderer.submit(it.presentation.toItems()) })
}

/**
 * The stage's [header] (frame label and toolbar) over its [body] (the cube and the Move key bar). The
 * body fills the rest of the stage, but never drops below [STAGE_BODY_MIN]: the cube's [CUBE_MIN] plus
 * one [KEYS_MIN] key row. In a stage too short for that (landscape, split screen, 200% type) the whole
 * stage scrolls instead, so the cube keeps its minimum and every Move key stays reachable (story 12.1).
 */
@Composable
private fun StageColumn(
    compactVirtual: Boolean,
    header: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    val verticalPadding = if (compactVirtual) COMPACT_VIRTUAL_STAGE_PADDING else Spacing.s2
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = Spacing.s2, vertical = verticalPadding)) {
        val viewport = if (constraints.hasBoundedHeight) constraints.maxHeight else 0
        val scroll = rememberScrollState()
        Layout(
            contents = listOf(header, body),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(scroll, enabled = scroll.maxValue > 0)
                    .semantics { isTraversalGroup = true }
                    .testTag("lesson:stageScroll"),
        ) { (headerMeasurables, bodyMeasurables), constraints ->
            val width = constraints.maxWidth
            val gap = Spacing.s1.roundToPx()
            val headers = headerMeasurables.map { it.measure(Constraints(maxWidth = width)) }
            val headerHeight = headers.maxOfOrNull { it.height } ?: 0
            // Header, gap, body, gap, and a bottom gap: the body takes what is left of the stage.
            val bodyHeight = maxOf(viewport - headerHeight - gap * 3, STAGE_BODY_MIN.roundToPx() + gap)
            val bodies = bodyMeasurables.map { it.measure(Constraints.fixed(width, bodyHeight)) }
            layout(width, headerHeight + bodyHeight + gap * 3) {
                headers.forEach { it.place(0, 0) }
                bodies.forEach { it.place(0, headerHeight + gap) }
            }
        }
    }
}

/**
 * The cube above the Move key bar. The keys take their natural height as long as the cube keeps
 * [CUBE_MIN]; past that (all key rows open at 200% type) they scroll instead of crushing the cube
 * and clipping the last rows. [StageColumn] never makes this shorter than [STAGE_BODY_MIN] plus the
 * gap, so the keys always get at least [KEYS_MIN].
 */
@Composable
private fun CubeAndKeys(
    modifier: Modifier,
    cube: @Composable () -> Unit,
    keys: (@Composable () -> Unit)?,
) {
    Layout(contents = listOfNotNull(cube, keys), modifier = modifier) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val gap = Spacing.s1.roundToPx()
        val keysMax = (height - CUBE_MIN.roundToPx() - gap).coerceAtLeast(0)
        val keyPlaceables =
            measurables.getOrNull(1).orEmpty().map {
                it.measure(Constraints(minWidth = width, maxWidth = width, maxHeight = keysMax))
            }
        val keysHeight = keyPlaceables.maxOfOrNull { it.height }?.let { it + gap } ?: 0
        val cubeHeight = (height - keysHeight).coerceAtLeast(0)
        val cubePlaceables = measurables[0].map { it.measure(Constraints.fixed(width, cubeHeight)) }
        layout(width, height) {
            cubePlaceables.forEach { it.place(0, 0) }
            keyPlaceables.forEach { it.place(0, cubeHeight + gap) }
        }
    }
}

/**
 * A demonstration on the session's net: from [from] (snapped to first when it is not the current
 * Cube State) plays [moves], one per [REORIENT_STEP_MILLIS] (stepped, not animated, under
 * [reduceMotion]), holds the last frame for a moment, then snaps the net back to the session's
 * current state. *Show me how* plays a turned cube's Cube Rotations from the current state; the Hint
 * Ladder's top rung plays the shown step's Moves from that step's authored start. A demonstration
 * only: it dispatches nothing, so the session (and its undo history) never changes (AD-3, AD-5),
 * and the net matches the session again once it ends. The caller cancels it before any session
 * interaction and restores the session's net itself.
 */
internal suspend fun demonstrateOnNet(
    host: SessionHost,
    renderer: CubeRenderer,
    from: CubeState,
    moves: List<Move>,
    reduceMotion: Boolean,
    onMove: (Move?) -> Unit = {},
    onShown: (CubeState?) -> Unit = {},
) {
    try {
        val held = host.state.value
        if (from != held.virtual) renderer.submit(listOf(PresentationItem.Snap(held.revision, from.toFacelets())))
        var shown = from
        onShown(shown)
        moves.forEach { move ->
            onMove(move)
            shown = shown.apply(move)
            onShown(shown)
            val target = shown.toFacelets()
            val item =
                if (reduceMotion) {
                    PresentationItem.Snap(held.revision, target)
                } else {
                    PresentationItem.Animate(move, held.revision, target)
                }
            renderer.submit(listOf(item))
            awaitFrameMillis(REORIENT_STEP_MILLIS)
        }
        awaitFrameMillis(REORIENT_HOLD_MILLIS)
        val now = host.state.value
        renderer.submit(listOf(PresentationItem.Snap(now.revision, now.virtual.toFacelets())))
    } finally {
        onMove(null)
        onShown(null)
    }
}

/** Suspends for [millis] on the Compose frame clock, timed by a tween as the renderer's own animations are. */
private suspend fun awaitFrameMillis(millis: Long) {
    animate(0f, 1f, animationSpec = tween(millis.toInt(), easing = LinearEasing)) { _, _ -> }
}

/** Reset changes something: a Move to take back or redo, or a later step to return from. */
private fun canReset(session: SessionState): Boolean =
    session.syncState == SyncState.VIRTUAL && (session.history.canUndo || session.history.canRedo || session.stepIndex > 0)

/**
 * The Objective-met pulse (0..1): a brief rise and fall of the target's `sticker-highlight` fill when
 * [satisfied] turns true while shown; always 0 under [reduceMotion].
 */
@Composable
private fun rememberObjectivePulse(
    satisfied: Boolean,
    reduceMotion: Boolean,
): Float {
    val pulse = remember { Animatable(0f) }
    var previous by remember { mutableStateOf(satisfied) }
    LaunchedEffect(satisfied) {
        val rose = satisfied && !previous
        previous = satisfied
        if (!rose || reduceMotion) {
            pulse.snapTo(0f)
            return@LaunchedEffect
        }
        pulse.animateTo(1f, tween(PULSE_MILLIS / 2, easing = LinearEasing))
        pulse.animateTo(0f, tween(PULSE_MILLIS / 2, easing = LinearEasing))
    }
    return pulse.value
}

/** Every edge and corner, so a pulse-only emphasis dims nothing. */
private val ALL_PIECES: Set<Piece> =
    CubeState.SOLVED.toFacelets().let { facelets -> (0 until Facelets.SIZE).mapNotNull { Piece.at(facelets, it) }.toSet() }

private const val PULSE_MILLIS = 600

/** Each net demonstration Move's slot (*Show me how*, the Hint Ladder's top rung): the renderer's flip ([Cube3DRenderer.TURN_MILLIS]) plus a pause. */
internal const val REORIENT_STEP_MILLIS = 600L

/** How long the net holds a demonstration's last frame before returning to the session's state. */
internal const val REORIENT_HOLD_MILLIS = 1_200L

/** Fit the cube bounding sphere on the compact virtual canvas (UX-DR23, #139). */
private const val COMPACT_VIRTUAL_FOV = 34.0

/** Give the compact virtual cube more room within the existing stage (UX-DR23, #139). */
private val COMPACT_VIRTUAL_STAGE_PADDING = Spacing.s1

private const val COMPACT_STAGE_FRACTION = 0.45f
private const val WIDE_STAGE_FRACTION = 0.55f
private val COMPACT_STAGE_MIN: Dp = 280.dp
private val CUBE_MIN: Dp = 96.dp

/** The Move keys' floor: one scrollable key row. */
private val KEYS_MIN: Dp = Spacing.touchMin

/** The stage body's floor (gap aside): the cube's minimum plus one key row; a shorter stage scrolls. */
private val STAGE_BODY_MIN: Dp = CUBE_MIN + KEYS_MIN
private val EXPANDED_PANEL_MAX: Dp = 560.dp
private val TOP_BAR_HEIGHT: Dp = 56.dp

/** The *Show me how* Recovery offer's label: learner-facing content text, resolved from `strings/en.json` (AD-6). */
internal val SHOW_ME_HOW_LABEL = TextKey("msg.recovery.offer.show-me-how")

/** The recovery prompt's *Undo* label (content text, AD-6). */
internal val UNDO_LABEL = TextKey("msg.recovery.offer.undo")

/** The recovery prompt's *Guide me back* label (content text, AD-6). */
internal val GUIDE_ME_BACK_LABEL = TextKey("msg.recovery.offer.guide-me-back")

/** The recovery prompt's *Try again* label (content text, AD-6). */
internal val TRY_AGAIN_LABEL = TextKey("msg.recovery.offer.try-again")

internal val DashedBorderKey = SemanticsPropertyKey<Boolean>("DashedBorder")

/** Certainty changes are announced by the frame's live region; initial insertion is silent. */
@Composable
internal fun FrameLabel(
    strings: ContentStrings,
    certainty: Certainty? = null,
    syncState: SyncState = SyncState.VIRTUAL,
    verified: Boolean = false,
) {
    val isPhysical = syncState != SyncState.VIRTUAL
    val tokens = CubentiaTheme.tokens
    val text =
        if (verified) {
            strings.resolve(ContentText("msg.physical.frame-verified"))
        } else if (isPhysical) {
            strings.resolve(ContentText("msg.physical.frame-expected"))
        } else {
            stringResource(R.string.frame_virtual)
        }
    val description =
        if (isPhysical || certainty == null) {
            null
        } else {
            stringResource(
                when (certainty) {
                    Certainty.VERIFIED -> R.string.certainty_verified
                    Certainty.LIKELY -> R.string.certainty_likely
                    Certainty.UNKNOWN -> R.string.certainty_unknown
                },
            )
        }
    val strokeWidth = 1.5.dp
    val strokePx = with(LocalDensity.current) { strokeWidth.toPx() }
    val dashPx = with(LocalDensity.current) { 4.dp.toPx() }
    val borderColor = tokens.inkSecondary
    val cornerRadiusPx = with(LocalDensity.current) { Radii.xs.toPx() }

    val baseModifier = Modifier.padding(start = Spacing.s2).testTag("stage:frame")
    val styledModifier =
        if (isPhysical && !verified) {
            baseModifier
                .drawBehind {
                    drawRoundRect(
                        color = borderColor,
                        topLeft = Offset(strokePx / 2, strokePx / 2),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(cornerRadiusPx),
                        style =
                            Stroke(
                                width = strokePx,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashPx, dashPx)),
                            ),
                    )
                }.padding(horizontal = Spacing.s2, vertical = 2.dp)
        } else {
            baseModifier
        }

    Row(verticalAlignment = Alignment.CenterVertically) {
        if (verified) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = tokens.statusVerified)
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (verified) tokens.statusVerified else tokens.inkSecondary,
            modifier =
                styledModifier.semantics {
                    traversalIndex = 0f
                    if (isPhysical && !verified) {
                        set(DashedBorderKey, true)
                    }
                    if (description != null) {
                        stateDescription = description
                        liveRegion = LiveRegionMode.Polite
                    }
                },
        )
    }
}
