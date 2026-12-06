package dev.cubentia.app.ui.shell

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import dev.cubentia.app.R
import dev.cubentia.app.content.CatalogState
import dev.cubentia.app.content.LessonCatalog
import dev.cubentia.app.content.twoLookMoves
import dev.cubentia.app.preferences.PreferenceProvider
import dev.cubentia.app.preferences.PreferenceStore
import dev.cubentia.app.random.KotlinRandomSource
import dev.cubentia.app.scan.QuickCheckCapture
import dev.cubentia.app.session.SessionHost
import dev.cubentia.app.solver.MethodSolutionCache
import dev.cubentia.app.solver.SolveDeadline
import dev.cubentia.app.solver.SolverLoad
import dev.cubentia.app.solver.SolverSource
import dev.cubentia.app.ui.components.TabLabel
import dev.cubentia.app.ui.freecube.FreeCubeScreen
import dev.cubentia.app.ui.freecube.FreeCubeViewModel
import dev.cubentia.app.ui.lesson.LessonScreen
import dev.cubentia.app.ui.library.AlgorithmDetailScreen
import dev.cubentia.app.ui.library.LibraryScreen
import dev.cubentia.app.ui.library.RequestedAlgorithmStatus
import dev.cubentia.app.ui.placement.PlacementFlowViewModel
import dev.cubentia.app.ui.placement.PlacementPhase
import dev.cubentia.app.ui.recognize.RecognizeFlowViewModel
import dev.cubentia.app.ui.recognize.RecognizePhase
import dev.cubentia.app.ui.settings.SettingsScreen
import dev.cubentia.app.ui.solve.SolutionStyleMemory
import dev.cubentia.app.ui.solve.SolutionStyleViewModel
import dev.cubentia.app.ui.solve.SolveFlowViewModel
import dev.cubentia.app.ui.solve.SolveScreen
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.welcome.WelcomeScreen
import dev.cubentia.application.port.AlgorithmStatusLoad
import dev.cubentia.application.port.FeatureFlag
import dev.cubentia.application.port.FeatureFlags
import dev.cubentia.application.port.showsBeta
import dev.cubentia.application.preference.Preference
import dev.cubentia.application.session.SessionKind
import dev.cubentia.application.usecase.PlanRecovery
import dev.cubentia.application.usecase.SolveByMethod
import dev.cubentia.application.usecase.StagePractice
import dev.cubentia.domain.content.AlgorithmId
import dev.cubentia.domain.content.AlgorithmStatus
import dev.cubentia.domain.content.ContentBundle
import dev.cubentia.domain.content.LessonId
import dev.cubentia.domain.content.StageId
import dev.cubentia.domain.lastlayer.RecognitionDiagram
import dev.cubentia.domain.lastlayer.RecognitionDiagramResult
import dev.cubentia.domain.tutor.StageProgress
import dev.cubentia.domain.tutor.StageStatus
import dev.cubentia.domain.tutor.TeachingMode
import dev.cubentia.domain.tutor.TwoLookMastery
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

/** The top-level destinations of the navigation shell. */
enum class Tab(
    @param:DrawableRes val icon: Int,
    @param:StringRes val label: Int,
) {
    LEARN(R.drawable.ic_learn, R.string.nav_learn),
    SOLVE(R.drawable.ic_solve, R.string.nav_solve),
    LIBRARY(R.drawable.ic_library, R.string.nav_library),
    YOU(R.drawable.ic_you, R.string.nav_you),
}

/**
 * The navigation shell (UX-DR7): Learn, Solve (color entry and the free cube), Library and You behind a `NavigationBar` when
 * compact and a `NavigationRail` from medium width. An open Lesson or Solve Playback replaces the shell as a
 * full-screen task flow, with no bar. The tab and the open Lesson survive configuration changes; the
 * Lesson's progress lives in [host]'s session. [flags] decides which Teaching Modes the Lesson offers:
 * *Test me* only while `TEST_ME` is enabled; `ADAPTIVE_ASSISTANCE` decides whether help adapts in the Lesson,
 * and at BETA the Assistance line carries the beta label (AD-18).
 * [showWelcome] offers Welcome on a cold start with no profile, after restore completes.
 */
@Composable
fun AppShell(
    host: SessionHost,
    catalog: LessonCatalog,
    freeCube: FreeCubeViewModel,
    showDebugToggles: Boolean,
    flags: FeatureFlags,
    modifier: Modifier = Modifier,
    preferenceStore: PreferenceStore =
        remember {
            PreferenceStore()
        },
    stagePractice: StagePractice = remember { StagePractice(KotlinRandomSource()) },
    showWelcome: Boolean = false,
    calibration: dev.cubentia.app.ui.settings.CalibrationSettings? = null,
    onScan: (() -> Unit)? = null,
    onQuickScan: (() -> Unit)? = null,
    quickCheck: QuickCheckCapture? = null,
    solveFlow: SolveFlowViewModel =
        remember {
            SolveFlowViewModel(
                object : SolverSource {
                    override val isReady = false

                    override suspend fun load(onGenerating: () -> Unit): SolverLoad = SolverLoad.Failed
                },
            )
        },
    onPlacementScan: (() -> Unit)? = null,
    placementFlow: PlacementFlowViewModel = remember { PlacementFlowViewModel() },
    onRecognize: (() -> Unit)? = null,
    recognizeFlow: RecognizeFlowViewModel = remember { RecognizeFlowViewModel() },
    solveDeadline: SolveDeadline = SolveDeadline.RELEASE,
    solutionStyles: SolutionStyleViewModel =
        remember(solveDeadline) {
            SolutionStyleViewModel(
                { SolveByMethod(it, deadlineMillis = solveDeadline.millis) },
                MethodSolutionCache(),
                SolutionStyleMemory(),
            )
        },
) {
    PreferenceProvider(preferenceStore) {
        ShellContent(
            host,
            catalog,
            freeCube,
            showDebugToggles,
            flags,
            modifier,
            stagePractice,
            preferenceStore,
            showWelcome,
            solveFlow,
            calibration,
            onScan,
            onQuickScan,
            quickCheck,
            onPlacementScan,
            placementFlow,
            onRecognize,
            recognizeFlow,
            solutionStyles,
            solveDeadline,
        )
        SkipCheckSaveFailedDialog(host, catalog, placementFlow)
    }
}

@Composable
private fun ShellContent(
    host: SessionHost,
    catalog: LessonCatalog,
    freeCube: FreeCubeViewModel,
    showDebugToggles: Boolean,
    flags: FeatureFlags,
    modifier: Modifier,
    stagePractice: StagePractice,
    preferenceStore: PreferenceStore,
    showWelcome: Boolean,
    solveFlow: SolveFlowViewModel,
    calibration: dev.cubentia.app.ui.settings.CalibrationSettings?,
    onScan: (() -> Unit)?,
    onQuickScan: (() -> Unit)?,
    quickCheck: QuickCheckCapture?,
    onPlacementScan: (() -> Unit)?,
    placementFlow: PlacementFlowViewModel,
    onRecognize: (() -> Unit)?,
    recognizeFlow: RecognizeFlowViewModel,
    solutionStyles: SolutionStyleViewModel,
    solveDeadline: SolveDeadline,
) {
    // Quick Check is a camera capture: like Scan it and calibration, it stays hidden while CAMERA_SCAN is OFF.
    @Suppress("NAME_SHADOWING")
    val quickCheck = quickCheck.takeIf { flags.isEnabled(FeatureFlag.CAMERA_SCAN) }
    LaunchedEffect(catalog) { catalog.load() }
    val content by catalog.state.collectAsState()
    val session by host.state.collectAsState()
    val solvePhase by solveFlow.phase.collectAsState()
    val recognize = rememberShellRecognizeState(recognizeFlow, flags, onRecognize)
    val pendingScan by solveFlow.pendingScan.collectAsState()
    val placement = rememberShellPlacementState(placementFlow)
    val algorithmStatusLoad by host.algorithmStatusLoad.collectAsState(null)
    var algorithmStatuses by remember { mutableStateOf<Map<AlgorithmId, AlgorithmStatus>>(emptyMap()) }
    LaunchedEffect(algorithmStatusLoad) {
        (algorithmStatusLoad as? AlgorithmStatusLoad.Loaded)?.let { algorithmStatuses = it.statuses }
    }
    val progressEvents by host.progressEvents.collectAsState()
    val attemptRecords by host.attemptRecords.collectAsState()
    val scope = rememberCoroutineScope()
    // Every saved value of the shell: these holders are always composed, above every route.
    val nav = rememberShellNavState(showWelcome)
    val practice = rememberShellPracticeState()
    val entryLevel = rememberShellEntryLevelState(placementFlow)
    val recognizeCases = rememberRecognizeCases(content)
    LaunchedEffect(nav.tab, nav.selectedStage, nav.scrollToTwoLook) {
        if (nav.tab == Tab.LEARN && nav.selectedStage == null && nav.scrollToTwoLook) {
            withFrameNanos { }
            nav.learnScroll.scrollTo(nav.learnScroll.maxValue)
            nav.scrollToTwoLook = false
        }
    }
    if (nav.settings) {
        SettingsScreen(
            // Calibration copy is content text: the rows wait for the content, and stay hidden while CAMERA_SCAN is OFF.
            calibration =
                calibration.takeIf {
                    content is CatalogState.Ready && flags.isEnabled(FeatureFlag.CAMERA_SCAN)
                },
            strings = (content as? CatalogState.Ready)?.strings,
            onClose = { nav.settings = false },
            onResetProgress = {
                // Runs in the shell's scope so closing Settings does not cancel the reset; navigates only on success.
                scope
                    .async {
                        host.resetProgress().also { reset ->
                            if (reset) {
                                nav.selectedStage = null
                                nav.twoLookLocked = false
                                nav.stageAbandoned = null
                                nav.welcomeAbandoned = false
                                // A Placement phase left by a late scan outcome must not render over the fresh Welcome.
                                placementFlow.reset()
                                preferenceStore.update(Preference.Onboarded(false))
                                nav.welcome = true
                            }
                        }
                    }.await()
            },
        )
        return
    }

    LaunchedEffect(content, host) { (content as? CatalogState.Ready)?.let { host.restore(it.bundle) } }
    LaunchedEffect(content, host, nav.welcome) {
        if (nav.welcome == null && content !is CatalogState.Loading) {
            if (content is CatalogState.Ready) host.awaitRestored()
            preferenceStore.awaitLoaded()
            nav.welcome =
                !preferenceStore.preferences.value.onboarded &&
                host.progressEvents.value.isEmpty() &&
                host.attemptRecords.value.isEmpty()
        }
    }
    if (nav.welcome == null) {
        Box(modifier.fillMaxSize().background(CubentiaTheme.tokens.surfaceBase))
        return
    }
    val ready = content as? CatalogState.Ready
    val placementMatcher = rememberPlacementMatcher(ready)
    RecognizeEvaluation(ready, recognizeFlow, recognize, recognizeCases)
    PlacementScanEvaluation(ready, placementFlow, placement, placementMatcher)
    val solveOnSolved = solveOnSolvedAction(ready, host, solveFlow, solutionStyles, practice)
    // Cancel a running solve and discard its scan baseline when the Learner leaves the Solve tab.
    LaunchedEffect(nav.tab) { if (nav.tab != Tab.SOLVE) solveFlow.leaveSolveTab() }
    // The *I know 2-look* OLL filter lasts one Library visit; leaving Learn ends a Placement run and the sheet opened there.
    LaunchedEffect(nav.tab) {
        if (nav.tab != Tab.LIBRARY && nav.libraryFilter.set != null) nav.libraryFilter = nav.libraryFilter.copy(set = null)
        if (nav.tab != Tab.LEARN) {
            placement.fromLearn = false
            entryLevel.findMyPlace = false
        }
    }
    LaunchedEffect(ready, pendingScan, nav.tab) {
        if (ready != null && pendingScan != null && nav.tab == Tab.SOLVE) {
            // A scan returned into a recreated process waits for the cold-start restore, so playback never races it.
            host.awaitRestored()
            solveFlow.takePendingScan()?.let { solveFlow.confirm(it, solveOnSolved) }
        }
    }
    val startPractice = algorithmPracticeStart(ready, host, solutionStyles, practice)
    if (ready != null && session.kind == SessionKind.SOLVE_PLAYBACK) {
        SolvePlaybackRoute(
            ready,
            session,
            host,
            scope,
            solveFlow,
            solvePhase,
            solutionStyles,
            algorithmStatuses,
            progressEvents,
            attemptRecords,
            quickCheck,
            nav,
            practice,
            startPractice,
            modifier,
        )
        return
    }

    val course = rememberShellCourse(ready, host, preferenceStore, placementFlow, recognizeFlow, nav, entryLevel, placement)
    EntryLevelWriteEffect(placementFlow, nav, entryLevel, course)
    val recognizeOffersPlacement = nav.tab == Tab.LIBRARY && nav.openAlgorithm == null && recognize.phase != RecognizePhase.Idle
    val placementStale =
        placementRunStale(placementFlow, placement, nav, practice, entryLevel, course, recognizeOffersPlacement)
    val entryLevelOrphaned = entryLevelOrphaned(entryLevel, placement.phase)
    val placementScan = placementScanAction(onPlacementScan, ready, flags)
    if (ready != null && placementScan != null && placement.phase != PlacementPhase.Idle && !placementStale &&
        !entryLevel.fromPlacement
    ) {
        PlacementRoute(
            ready,
            host,
            placementFlow,
            placement,
            entryLevel,
            course,
            progressEvents,
            placementScan,
            modifier,
        )
        return
    }
    if (ready != null && entryLevel.from != null && !entryLevelOrphaned && practice.openSkipCheck == null) {
        EntryLevelRoute(
            ready,
            placementFlow,
            entryLevel,
            placement,
            practice,
            course,
            placementScan,
            flags,
            session,
            progressEvents,
            attemptRecords,
            modifier,
        )
        return
    }
    if (nav.welcome == true && practice.openSkipCheck == null) {
        WelcomeScreen(
            onImNew = course::startStageOne,
            onStartFromCube = placementScan,
            strings = ready?.strings,
            onCanAlreadySolve = entryLevel::openFromWelcome,
            flags = flags,
            preferenceStore = preferenceStore,
            abandoned = nav.welcomeAbandoned,
            modifier = modifier,
        )
        return
    }
    val entry = nav.openLesson?.let { ready?.find(LessonId(it)) }
    if (ready != null && entry != null) {
        val lessonAlgorithms = ready.bundle.lessonAlgorithms[entry.lesson.id].orEmpty()
        val notStarted = algorithmsToOffer(lessonAlgorithms, algorithmStatusLoad)
        val recognition =
            remember(entry.lesson.id) {
                recognitionDiagramFor(ready.bundle, entry.lesson.id)
            }
        LessonScreen(
            quickCheck = quickCheck,
            planRecovery = remember(solveDeadline) { PlanRecovery(deadlineMillis = solveDeadline.millis) },
            host = host,
            entry = entry,
            strings = ready.strings,
            modes = availableModes(flags),
            onClose = { nav.openLesson = null },
            modifier = modifier,
            adaptiveAssistance = flags.level(FeatureFlag.ADAPTIVE_ASSISTANCE),
            testMe = flags.level(FeatureFlag.TEST_ME),
            isTwoLook = entry.stage in ready.bundle.twoLookStages,
            recognition = recognition,
            offerAlgorithms = notStarted,
            onAddToLearning = {
                // The host re-checks each persisted status in the write step; the collected map may be stale.
                notStarted.map { host.startLearning(it) }.all { it }
            },
            onPracticeNewScramble = {
                nav.openLesson = null
                practice.practiceAfterLesson(ready, entry.stage)
            },
            twoLookStages = ready.bundle.twoLookStages,
            stages = ready.bundle.stages,
            onNextStage = { nextStageId ->
                nav.openLesson = null
                practice.openPractice = null
                nav.selectedStage = nextStageId.value
                nav.tab = Tab.LEARN
            },
        )
        return
    }

    val twoLookMoves = rememberTwoLookMoves(ready)
    val practiceEntry = rememberPracticeEntry(ready, practice, stagePractice)
    if (ready != null && practiceEntry != null) {
        PracticeLessonRoute(
            ready,
            practiceEntry,
            twoLookMoves,
            host,
            scope,
            nav,
            practice,
            quickCheck,
            solveDeadline,
            modifier,
        )
        return
    }

    val skipCheckEntry = rememberSkipCheckEntry(ready, practice, stagePractice)
    if (ready != null && skipCheckEntry != null) {
        SkipCheckRoute(
            ready,
            skipCheckEntry,
            host,
            nav,
            practice,
            course,
            quickCheck,
            solveDeadline,
            modifier,
        )
        return
    }
    // Back from another tab returns to Learn first; back from Stage detail returns to the Stage list before leaving the app.
    BackHandler(
        enabled =
            nav.tab != Tab.LEARN || nav.selectedStage != null || nav.twoLookLocked || practice.openPractice != null ||
                practice.openSkipCheck != null,
    ) {
        if (practice.openSkipCheck != null) {
            leaveSkipCheckByBack(nav, practice, course)
        } else if (practice.openPractice != null) {
            practice.closePractice(scope, host)
        } else if (nav.tab == Tab.LIBRARY && nav.openAlgorithm != null) {
            nav.openAlgorithm = null
        } else if (nav.tab == Tab.LIBRARY && recognize.phase != RecognizePhase.Idle) {
            recognizeFlow.reset()
        } else if (nav.tab != Tab.LEARN) {
            nav.tab = Tab.LEARN
        } else {
            nav.selectedStage = null
            nav.twoLookLocked = false
        }
    }

    val allStagesFinished =
        ready != null && ready.bundle.stages.isNotEmpty() &&
            ready.bundle.stages.all { stage ->
                val s = StageProgress.status(stage, ready.bundle.stages, progressEvents)
                s == StageStatus.SKIPPED || s == StageStatus.SKIPPED_BY_PLACEMENT || s == StageStatus.COMPLETED ||
                    s == StageStatus.MASTERED
            }

    val destination: @Composable (Modifier, WindowWidthClass) -> Unit = { destinationModifier, widthClass ->
        when (nav.tab) {
            Tab.LIBRARY -> {
                val algorithm = ready?.bundle?.algorithms?.firstOrNull { it.id.value == nav.openAlgorithm }
                val case = ready?.bundle?.cases?.firstOrNull { it.id == algorithm?.caseId }
                if (algorithm != null && case != null && ready != null) {
                    val requestedStatus = remember(algorithm.id) { RequestedAlgorithmStatus() }
                    AlgorithmDetailScreen(
                        case,
                        algorithm,
                        ready.strings,
                        {
                            nav.openAlgorithm = null
                        },
                        destinationModifier.background(CubentiaTheme.tokens.surfaceBase).safeDrawingPadding(),
                        status =
                            requestedStatus.shown(
                                algorithmStatuses[algorithm.id] ?: AlgorithmStatus.NOT_STARTED,
                            ),
                        autoPlay = nav.autoPlayAlgorithm,
                        onPractice = { fromSetUp -> scope.launch { startPractice(algorithm, fromSetUp) } },
                        pausesLesson = session.kind?.takesMoves == true,
                        onSetStatus = { status ->
                            requestedStatus.request(status)
                            scope.launch { requestedStatus.settled(host.setAlgorithmStatus(algorithm.id, status)) }
                        },
                    )
                } else if (ready != null && recognize.scan != null && recognize.phase != RecognizePhase.Idle) {
                    ShellRecognizeScreen(
                        ready,
                        recognizeFlow,
                        recognize,
                        recognize.scan,
                        placementScan,
                        flags,
                        nav,
                        destinationModifier.background(CubentiaTheme.tokens.surfaceBase).safeDrawingPadding(),
                    )
                } else {
                    LibraryScreen(
                        content,
                        widthClass,
                        nav.libraryFilter,
                        { nav.libraryFilter = it },
                        nav.libraryGrid,
                        {
                            nav.selectedStage = null
                            nav.tab = Tab.LEARN
                            nav.scrollToTwoLook = allStagesFinished
                            nav.twoLookLocked = !allStagesFinished
                        },
                        destinationModifier
                            .background(
                                CubentiaTheme.tokens.surfaceBase,
                            ).safeDrawingPadding(),
                        statuses = algorithmStatuses,
                        familyChipsScroll = nav.libraryFamilyChips,
                        onOpenAlgorithm = {
                            nav.autoPlayAlgorithm = false
                            nav.openAlgorithm = it.value
                        },
                        onRecognize = recognize.scan,
                        recognizeBeta = flags.showsBeta(FeatureFlag.CASE_RECOGNITION),
                    )
                }
            }

            Tab.YOU -> {
                YouScreen(
                    catalog = content,
                    progressEvents = progressEvents,
                    attemptRecords = attemptRecords,
                    onSettings = { nav.settings = true },
                    modifier = destinationModifier,
                )
            }

            Tab.LEARN -> {
                LearnScreen(
                    catalog = content,
                    continueEntry =
                        if (session.kind?.isTaught == true) {
                            session.lesson?.let { ready?.find(it.id) }
                        } else {
                            twoLookPracticeContinue(session, ready)
                        },
                    progressEvents = progressEvents,
                    attemptRecords = attemptRecords,
                    selectedStage = nav.selectedStage?.let(::StageId),
                    onSelectStage = {
                        nav.selectedStage = it?.value
                        nav.stageAbandoned = null
                    },
                    onOpen = {
                        if (it == TwoLookMastery.PRACTICE_ID) {
                            // Resumes the live LL practice (also after a cold-start restore) on its own scramble.
                            practice.openTwoLookPractice(session.lesson?.entryState)
                        } else {
                            nav.openLesson = it.value
                        }
                    },
                    onPracticeStage = practice::openStagePractice,
                    skipCheckEnabled = true,
                    onSkipCheck = { stageId ->
                        practice.openCheck(stageId.value)
                        nav.stageAbandoned = null
                    },
                    abandonedSkipCheckStage = nav.stageAbandoned?.let(::StageId),
                    skipCheckWarningKey = checkEndsKey(session),
                    twoLookProgress =
                        ready?.let {
                            TwoLookMastery.evaluate(
                                it.bundle.twoLookStages,
                                attemptRecords,
                                progressEvents,
                                it.bundle.tutorConfig.twoLookSolvesRequired,
                            )
                        },
                    showFasterLastLayer = allStagesFinished,
                    onTwoLookPractice = { practice.openTwoLookPractice(ready) },
                    showTwoLookLocked = nav.twoLookLocked && !allStagesFinished,
                    onCloseTwoLookLocked = { nav.twoLookLocked = false },
                    scrollState = nav.learnScroll,
                    onFindMyPlace = { entryLevel.findMyPlace = true }.takeIf { ready != null },
                    // The inset area takes surfaceBase too, not the window background.
                    modifier = destinationModifier.background(CubentiaTheme.tokens.surfaceBase).safeDrawingPadding(),
                )
                if (entryLevel.findMyPlace && ready != null && nav.selectedStage == null) {
                    ShellFindMyPlace(ready, entryLevel, placement, placementScan, flags)
                }
            }

            Tab.SOLVE -> {
                if (ready != null) {
                    SolveScreen(
                        solveFlow,
                        ready.strings,
                        freeCube,
                        showDebugToggles,
                        session.kind?.takesMoves == true,
                        onScan = onScan.takeIf { flags.isEnabled(FeatureFlag.CAMERA_SCAN) },
                        onQuickScan = onQuickScan.takeIf { flags.isEnabled(FeatureFlag.QUICK_SCAN) },
                        quickScanBeta = flags.showsBeta(FeatureFlag.QUICK_SCAN),
                        scanBeta = flags.showsBeta(FeatureFlag.CAMERA_SCAN),
                        onLearn = {
                            solveFlow.closeEditor()
                            nav.tab = Tab.LEARN
                        },
                        onSolved = solveOnSolved,
                        // Edge-to-edge: the themed surface fills the bar area while controls sit inside the safe area.
                        modifier = destinationModifier.background(CubentiaTheme.tokens.surfaceBase).safeDrawingPadding(),
                    )
                } else {
                    // The solve flow needs content copy; until it loads (or if it fails) the free cube stays usable.
                    FreeCubeScreen(
                        viewModel = freeCube,
                        showDebugToggles = showDebugToggles,
                        modifier = destinationModifier,
                        strings =
                            dev.cubentia.app.content
                                .ContentStrings(emptyMap()),
                    )
                }
            }
        }
    }
    BoxWithConstraints(modifier.fillMaxSize().testTag("shell")) {
        val widthClass = WindowWidthClass.of(maxWidth.value)
        if (widthClass == WindowWidthClass.COMPACT) {
            Scaffold(
                containerColor = CubentiaTheme.tokens.surfaceBase,
                bottomBar = {
                    NavigationBar(containerColor = CubentiaTheme.tokens.surfaceRaised, modifier = Modifier.testTag("nav:bar")) {
                        Tab.entries.forEach { item ->
                            NavigationBarItem(
                                selected = nav.tab == item,
                                onClick = { nav.tab = item },
                                icon = { Icon(painterResource(item.icon), contentDescription = null) },
                                label = { TabLabel(stringResource(item.label)) },
                                modifier = Modifier.testTag("nav:${item.name.lowercase()}"),
                            )
                        }
                    }
                },
            ) { padding ->
                Box(
                    Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding),
                ) { destination(Modifier.fillMaxSize(), widthClass) }
            }
        } else {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    containerColor = CubentiaTheme.tokens.surfaceRaised,
                    modifier = Modifier.fillMaxHeight().testTag("nav:rail"),
                ) {
                    Tab.entries.forEach { item ->
                        NavigationRailItem(
                            selected = nav.tab == item,
                            onClick = { nav.tab = item },
                            icon = { Icon(painterResource(item.icon), contentDescription = null) },
                            label = { TabLabel(stringResource(item.label)) },
                            modifier = Modifier.testTag("nav:${item.name.lowercase()}"),
                        )
                    }
                }
                Surface(
                    Modifier.weight(1f).fillMaxHeight(),
                    color = CubentiaTheme.tokens.surfaceBase,
                    contentColor = CubentiaTheme.tokens.inkPrimary,
                ) {
                    destination(Modifier.fillMaxSize(), widthClass)
                }
            }
        }
    }
}

/** The Teaching Modes a Lesson offers under [flags]: every mode, less *Test me* while `TEST_ME` is off (AD-18). */
internal fun availableModes(flags: FeatureFlags): List<TeachingMode> =
    TeachingMode.entries.filter { it != TeachingMode.TEST_ME || flags.isEnabled(FeatureFlag.TEST_ME) }

internal fun algorithmsToOffer(
    ids: List<AlgorithmId>,
    load: AlgorithmStatusLoad?,
): List<AlgorithmId> {
    val statuses = (load as? AlgorithmStatusLoad.Loaded)?.statuses ?: return emptyList()
    return ids.filter { (statuses[it] ?: AlgorithmStatus.NOT_STARTED) == AlgorithmStatus.NOT_STARTED }
}

internal fun recognitionDiagramFor(
    bundle: ContentBundle,
    lessonId: LessonId,
): RecognitionDiagram? =
    bundle.lessonAlgorithms[lessonId]?.firstOrNull()?.let { id ->
        bundle.algorithms.firstOrNull { it.id == id }?.let { algorithm ->
            (RecognitionDiagram.derive(algorithm) as? RecognitionDiagramResult.Derived)?.diagram
        }
    }
