package dev.cubentia.app.ui.freecube

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import dev.cubentia.app.R
import dev.cubentia.app.content.ContentStrings
import dev.cubentia.app.preferences.LocalHaptics
import dev.cubentia.app.preferences.LocalPreferenceStore
import dev.cubentia.app.preferences.LocalRenderStyle
import dev.cubentia.app.render.ViewRotatedBadge
import dev.cubentia.app.ui.editor.colorName
import dev.cubentia.app.ui.lesson.rememberReduceMotion
import dev.cubentia.app.ui.theme.CubentiaTheme
import dev.cubentia.app.ui.theme.SecondaryButton
import dev.cubentia.app.ui.theme.Spacing
import dev.cubentia.application.preference.Preference
import dev.cubentia.domain.cube.Color
import dev.cubentia.domain.cube.CubeRotation
import dev.cubentia.domain.cube.Face
import dev.cubentia.domain.cube.MoveHistory
import dev.cubentia.domain.input.MoveIntent
import dev.cubentia.domain.input.ViewOrbit
import kotlinx.coroutines.delay

/**
 * The free cube (FR-1, FR-3): the cube stage (toolbar, frame label, 2D net, name caption) over the
 * Move key bar and the Haptics switch, then the debug toggles when [showDebugToggles]. The caller's
 * [header] sits above them. In a short landscape window the stage takes the full height instead, with
 * the header and the controls scrolling in a pane beside it (GH-519).
 */
@Composable
fun FreeCubeScreen(
    viewModel: FreeCubeViewModel,
    showDebugToggles: Boolean,
    modifier: Modifier = Modifier,
    strings: ContentStrings = ContentStrings(emptyMap()),
    header: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val preferenceStore = LocalPreferenceStore.current
    val hapticsEnabled = LocalHaptics.current
    val tokens = CubentiaTheme.tokens
    var caption by rememberSaveable { mutableStateOf<String?>(null) }
    var front by remember { mutableStateOf<Color?>(null) }
    var notice by remember { mutableStateOf(0) }
    LaunchedEffect(notice) {
        if (front != null) {
            delay(FRONT_NOTICE_MILLIS)
            front = null
        }
    }
    val commit: (MoveIntent) -> Unit = { intent ->
        caption = null
        viewModel.onMoveIntent(intent)
        if (intent.move is CubeRotation) {
            front =
                viewModel.history.state.orientation
                    .colorAt(Face.F)
            notice++
        }
    }
    val stage: @Composable (Modifier) -> Unit = { stageModifier ->
        CubeStage(
            viewModel = viewModel,
            caption = caption,
            front = front,
            onMoveIntent = commit,
            strings = strings,
            onClearCaption = {
                caption = null
                front = null
            },
            modifier = stageModifier.testTag("freeCube:stage"),
        )
    }
    val controls: @Composable (Modifier) -> Unit = { controlsModifier ->
        Column(
            modifier = controlsModifier,
            verticalArrangement = Arrangement.spacedBy(Spacing.s3),
        ) {
            MoveKeyBar(
                onMove = { commit(MoveIntent(it)) },
                onShowName = { caption = it },
                modifier = Modifier.fillMaxWidth(),
            )
            LabelledSwitch(R.string.free_cube_haptics, "freeCube:haptics", hapticsEnabled, {
                preferenceStore.update(
                    Preference
                        .Haptics(it),
                )
            })
            if (showDebugToggles) {
                DebugToggles(viewModel)
            }
        }
    }
    // The window can cross between the two layouts while composed (rotation, split screen): the stage
    // and the controls move with their state, and the renderer's one Android view moves with the stage.
    val movableStage = remember { movableContentOf { slot: @Composable (Modifier) -> Unit, m: Modifier -> slot(m) } }
    val movableControls = remember { movableContentOf { slot: @Composable (Modifier) -> Unit, m: Modifier -> slot(m) } }
    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .background(tokens.surfaceBase)
                .safeDrawingPadding(),
    ) {
        val sideBySide = maxWidth > maxHeight && maxHeight < SHORT_WINDOW_HEIGHT && maxWidth >= SIDE_BY_SIDE_MIN_WIDTH
        if (sideBySide) {
            Row(
                modifier = Modifier.fillMaxSize().padding(Spacing.s4).semantics { isTraversalGroup = true },
                horizontalArrangement = Arrangement.spacedBy(Spacing.s3),
            ) {
                movableStage(
                    stage,
                    Modifier.weight(STAGE_SHARE).fillMaxHeight().semantics { traversalIndex = 1f },
                )
                Column(
                    modifier =
                        Modifier
                            .weight(1f - STAGE_SHARE)
                            .fillMaxHeight()
                            // A scroll container is its own traversal group, which would keep the header and
                            // the Move keys together: TalkBack keeps the header, stage, keys order.
                            .semantics { isTraversalGroup = false }
                            .verticalScroll(rememberScrollState())
                            .testTag("freeCube:pane"),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s3),
                ) {
                    if (header != null) {
                        Column(
                            modifier =
                                Modifier.fillMaxWidth().semantics {
                                    isTraversalGroup = true
                                    traversalIndex = 0f
                                },
                            content = header,
                        )
                    }
                    movableControls(
                        controls,
                        Modifier.fillMaxWidth().semantics {
                            isTraversalGroup = true
                            traversalIndex = 2f
                        },
                    )
                }
            }
        } else if (maxWidth > maxHeight && maxHeight < SHORT_WINDOW_HEIGHT) {
            // GH #558: a short landscape window too narrow for two panes (small phone, split screen): the page scrolls and
            // the stage keeps the window's full height, so the cube stays readable instead of sharing a few dp with the controls.
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).testTag("freeCube:page")) {
                if (header != null) {
                    Column(Modifier.fillMaxWidth(), content = header)
                }
                Column(
                    Modifier.fillMaxWidth().padding(Spacing.s4),
                    verticalArrangement = Arrangement.spacedBy(Spacing.s3),
                ) {
                    movableStage(
                        stage,
                        Modifier.fillMaxWidth().height(
                            this@BoxWithConstraints.maxHeight.minus(Spacing.s4 * 2).coerceAtLeast(NARROW_STAGE_MIN),
                        ),
                    )
                    movableControls(controls, Modifier.fillMaxWidth())
                }
            }
        } else {
            // GH #558: a header grown by large type scrolls within its share, so it never squeezes the cube away.
            val headerMax = max(maxHeight / 3, maxHeight - STAGE_MIN - CONTROLS_MIN - Spacing.s4 * 2 - Spacing.s3)
            Column(Modifier.fillMaxSize()) {
                if (header != null) {
                    Column(Modifier.fillMaxWidth().heightIn(max = headerMax).verticalScroll(rememberScrollState()), content = header)
                }
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f).padding(Spacing.s4)) {
                    // The controls take at most half the height (scrolling when they need more), and never so
                    // much that the stage drops below its minimum, e.g. at 200% font scale (AC2, story 12.1).
                    // In a short window (split screen) they still keep CONTROLS_MIN so the Move keys stay reachable.
                    val half = (maxHeight - Spacing.s3) / 2
                    val controlsMax =
                        max(min(half, maxHeight - Spacing.s3 - STAGE_MIN), min(half, CONTROLS_MIN)).coerceAtLeast(0.dp)
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(Spacing.s3),
                    ) {
                        movableStage(stage, Modifier.fillMaxWidth().weight(1f))
                        movableControls(
                            controls,
                            Modifier.fillMaxWidth().heightIn(max = controlsMax).verticalScroll(rememberScrollState()),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CubeStage(
    viewModel: FreeCubeViewModel,
    caption: String?,
    front: Color?,
    onMoveIntent: (MoveIntent) -> Unit,
    strings: ContentStrings,
    onClearCaption: () -> Unit,
    modifier: Modifier,
) {
    val tokens = CubentiaTheme.tokens
    val history = viewModel.history
    val frameLabel =
        if (front == null) {
            stringResource(R.string.frame_virtual)
        } else {
            stringResource(R.string.frame_virtual_front, stringResource(colorName(front)))
        }
    Column(
        modifier =
            modifier
                .background(tokens.surfaceStage, MaterialTheme.shapes.large)
                .padding(Spacing.s2)
                .semantics { isTraversalGroup = true },
    ) {
        FlowRow(itemVerticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            FlowRow(
                itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.s2),
                modifier =
                    Modifier.semantics {
                        isTraversalGroup = true
                        traversalIndex = 0f
                    },
            ) {
                Text(
                    text = frameLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = tokens.inkSecondary,
                    modifier =
                        Modifier.padding(start = Spacing.s2).testTag("stage:frame").semantics {
                            // Announce the front notice only, not the return to the plain frame label.
                            if (front != null) liveRegion = LiveRegionMode.Polite
                        },
                )
                ViewRotatedBadge(viewModel.renderer, strings)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier =
                    Modifier.weight(1f).semantics {
                        isTraversalGroup = true
                        traversalIndex = 3f
                    },
            ) {
                Spacer(Modifier.weight(1f))
                ToolbarButton(R.drawable.ic_undo, R.string.toolbar_undo, "toolbar:undo", history.canUndo) {
                    onClearCaption()
                    viewModel.onUndo()
                }
                ToolbarButton(R.drawable.ic_redo, R.string.toolbar_redo, "toolbar:redo", history.canRedo) {
                    onClearCaption()
                    viewModel.onRedo()
                }
                ToolbarButton(R.drawable.ic_reset, R.string.toolbar_reset, "toolbar:reset", history != MoveHistory()) {
                    onClearCaption()
                    viewModel.onReset()
                }
                ViewControls(viewModel.renderer)
            }
        }
        // GH #558: a long Move name at large type floats up over the cube, so it never shrinks the canvas.
        Box(Modifier.fillMaxWidth().weight(1f)) {
            viewModel.renderer.Content(
                style = LocalRenderStyle.current,
                onMoveIntent = onMoveIntent,
                reduceMotion = rememberReduceMotion(),
                strings = strings,
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(bottom = Spacing.s5)
                        .padding(Spacing.s2)
                        .semantics {
                            isTraversalGroup = true
                            traversalIndex = 1f
                        },
            )
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(min = Spacing.s5), contentAlignment = Alignment.Center) {
                if (caption != null) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.inkPrimary,
                        textAlign = TextAlign.Center,
                        modifier =
                            Modifier
                                .background(tokens.surfaceStage)
                                .padding(horizontal = Spacing.s2)
                                .testTag("stage:caption")
                                .semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ToolbarButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
) = ToolbarButton(icon, stringResource(label), tag, enabled, onClick)

@Composable
internal fun ToolbarButton(
    @DrawableRes icon: Int,
    label: String,
    tag: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val tokens = CubentiaTheme.tokens
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors =
            IconButtonDefaults.iconButtonColors(
                contentColor = tokens.inkPrimary,
                disabledContentColor = tokens.inkDisabled,
            ),
        modifier = Modifier.testTag(tag).size(Spacing.touchMin),
    ) {
        Icon(painter = painterResource(icon), contentDescription = label)
    }
}

@Composable
private fun DebugToggles(viewModel: FreeCubeViewModel) {
    val preferenceStore = LocalPreferenceStore.current
    var objective by rememberSaveable { mutableStateOf(false) }
    LabelledSwitch(R.string.debug_glyphs, "debug:glyphs", LocalRenderStyle.current.colorBlindGlyphs, {
        preferenceStore.update(
            Preference
                .ColorBlindGlyphs(it),
        )
    })
    LabelledSwitch(R.string.debug_objective, "debug:objective", objective) { objective = it }
    SecondaryButton(
        onClick = viewModel::onScramble,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().heightIn(min = Spacing.touchMin).testTag("debug:scramble"),
    ) {
        Text(text = stringResource(R.string.debug_scramble), color = CubentiaTheme.tokens.inkPrimary)
    }
    if (objective) {
        ObjectiveOverlay(viewModel, Modifier.fillMaxWidth())
    }
}

@Composable
private fun LabelledSwitch(
    @StringRes label: Int,
    tag: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = Spacing.touchMin)
                .testTag(tag)
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
    ) {
        Text(
            text = stringResource(label),
            style = MaterialTheme.typography.bodyLarge,
            color = CubentiaTheme.tokens.inkPrimary,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = null)
    }
}

internal const val FRONT_NOTICE_MILLIS = 1500L

/** The cube stage's minimum height, matching the Lesson stage (compact stage at least 280dp). */
private val STAGE_MIN = 280.dp

/** The controls' floor in a short window: two rows of Move keys. */
private val CONTROLS_MIN = Spacing.touchMin * 2

/** Below this height (the compact-height breakpoint) a landscape window lays the stage and controls side by side. */
private val SHORT_WINDOW_HEIGHT = 480.dp

/** The narrowest window with room for two panes: here the stage's share still fits its toolbar's four 48dp buttons (GH #558). */
private val SIDE_BY_SIDE_MIN_WIDTH = 440.dp

/** The stage's floor in a narrow short window, where it takes the window's height and the page scrolls. */
private val NARROW_STAGE_MIN = 200.dp

/** The stage's share of the side-by-side width; wide enough to keep its header on one row at 200% font scale on a phone. */
private const val STAGE_SHARE = 0.55f
