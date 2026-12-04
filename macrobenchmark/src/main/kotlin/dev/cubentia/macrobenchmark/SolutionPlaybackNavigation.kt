package dev.cubentia.macrobenchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Condition
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

internal fun MacrobenchmarkScope.openSolutionPlayback() {
    val first =
        checkNotNull(
            device.wait(
                Condition<UiDevice, UiObject2?> { ui ->
                    ui.findObject(By.desc(PLAY_OR_PAUSE)) ?: ui.findObject(By.text(SOLVE_OR_WELCOME))
                },
                TIMEOUT_MS,
            ),
        ) {
            "No Solution Playback transport, Welcome button, or Solve tab after launch " +
                "(a restored physical-mode playback has no transport: switch it to virtual first)"
        }
    if (first.contentDescription == "Play" || first.contentDescription == "Pause") return
    if (first.text == IM_NEW) first.click()
    device.requireObject(By.text(SOLVE_TAB), "Solve tab").click()
    device.requireObject(By.text("Enter colors"), "Solve tab Enter colors button").click()

    device.requireObject(By.desc("White sticker, up face, position 8"), "Manual Cube Editor up-face sticker")
    // The editor accepts only when every face is entered, so every non-center sticker is painted:
    // the UF and UB edges flipped, every other sticker its own solved color.
    for ((face, solved) in FACES) {
        for (position in 1..9) {
            if (position == 5) continue
            paintSticker(face, position, FLIPPED[face to position] ?: solved)
        }
    }
    // The "Accept" text reports enabled even while its button is disabled, so wait on the clickable button.
    editorObject(By.clickable(true).enabled(true).hasDescendant(By.text("Accept")), "enabled Accept button").click()
    device.requireObject(By.desc("Play"), "Solution Playback Play after solving the edited cube", SOLVE_TIMEOUT_MS)
}

private val FACES = listOf("Up" to "White", "Right" to "Red", "Front" to "Green", "Down" to "Yellow", "Left" to "Orange", "Back" to "Blue")
private val FLIPPED = mapOf(("Up" to 8) to "Green", ("Up" to 2) to "Blue", ("Front" to 2) to "White", ("Back" to 2) to "White")

private fun MacrobenchmarkScope.paintSticker(
    face: String,
    position: Int,
    newColor: String,
) {
    val upTab = By.desc("Up face")
    val onePerFace = device.hasObject(upTab)
    if (onePerFace) editorObject(By.desc("$face face"), "$face face tab").click()

    val sticker = "${face.lowercase()} face, position $position"
    editorObject(By.desc(Pattern.compile(".* sticker, ${Pattern.quote(sticker)}")), sticker).click()
    val swatch = By.desc(newColor)
    val visibleSwatch = device.findObject(swatch)
    if (visibleSwatch != null) {
        visibleSwatch.click()
    } else {
        editorObject(swatch, "$newColor swatch").click()
        val top = if (onePerFace) upTab else By.desc("White sticker, up face, position 1")
        editorObject(top, "top of the sticker editor", Direction.UP)
    }
}

private fun MacrobenchmarkScope.editorObject(
    selector: BySelector,
    name: String,
    direction: Direction = Direction.DOWN,
): UiObject2 {
    fun scroll(towards: Direction): UiObject2? =
        device
            .requireObject(By.scrollable(true), "Manual Cube Editor scroll area for $name")
            .scrollUntil(towards, Until.findObject(selector))
    // Where the net is taller than the screen, the target can also lie behind the viewport, so try both ways.
    return checkNotNull(
        device.findObject(selector)
            ?: scroll(direction)
            ?: scroll(Direction.reverse(direction))
            ?: device.wait(Until.findObject(selector), TIMEOUT_MS),
    ) { "Manual Cube Editor shows no $name" }
}

internal fun MacrobenchmarkScope.pausePlayback() {
    device.findObject(By.desc("Pause"))?.click()
    device.requireObject(By.desc("Play"), "paused Solution Playback Play")
}

/**
 * A transport button (`playback:*`) while the app has it enabled. Select the button by resource ID:
 * its content description sits on a child node, which reports enabled even when the button is disabled.
 */
internal fun enabledTransportButton(tag: String): BySelector = By.res(tag).enabled(true)

/** Steps a paused Solution Playback back to boundary 0, where the app disables Step back. */
internal fun MacrobenchmarkScope.rewindPlayback() {
    fun stepBack() = device.requireObject(By.res(PLAYBACK_BACK), "Solution Playback Step back")
    repeat(MAX_REWIND_STEPS) {
        val button = stepBack()
        if (!button.isEnabled) return
        button.click()
        device.waitForIdle()
    }
    check(!stepBack().isEnabled) { "Solution Playback is not at boundary 0 after $MAX_REWIND_STEPS Step backs" }
}

internal fun UiDevice.requireObject(
    selector: BySelector,
    name: String,
    timeoutMs: Long = TIMEOUT_MS,
): UiObject2 = checkNotNull(wait(Until.findObject(selector), timeoutMs)) { "Missing $name" }

internal fun MacrobenchmarkScope.requirePlaybackView(tag: String) {
    val stage = By.res(tag)
    if (!device.hasObject(stage)) {
        device.requireObject(By.res("playback:viewSwitch"), "Solution Playback view switch").click()
    }
    device.requireObject(stage, "Solution Playback stage with resource ID $tag")
}

internal const val PLAYBACK_RESTART = "playback:restart"
internal const val PLAYBACK_PLAY_PAUSE = "playback:playPause"
internal const val PLAYBACK_FORWARD = "playback:forward"
private const val PLAYBACK_BACK = "playback:back"

/** Well above the length of any Solution the edited cube yields, so only a stuck transport reaches it. */
private const val MAX_REWIND_STEPS = 64
private const val SOLVE_TAB = "Solve"
private const val IM_NEW = "I'm new"
private val SOLVE_OR_WELCOME = Pattern.compile("${Pattern.quote(SOLVE_TAB)}|${Pattern.quote(IM_NEW)}")
private val PLAY_OR_PAUSE = Pattern.compile("Play|Pause")
private const val TIMEOUT_MS = 5_000L
private const val SOLVE_TIMEOUT_MS = 60_000L
