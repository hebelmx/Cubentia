package dev.cubentia.domain.recognition.continuous.session

import java.io.File

/*
 * Story 10.34, GH #497: reading recorded session directories. Only offline replay and tests read them, so this directory is
 * not part of the shipped `:core:domain` jar: the evaluation source set and the app's debug test source sets compile it.
 */

/** A session directory counts only once renamed from its `.tmp-` name with its manifest written. */
fun ContinuousSessionFormat.isComplete(dir: File): Boolean =
    dir.isDirectory && !dir.name.startsWith(TEMP_PREFIX) && File(dir, MANIFEST).isFile

/** The complete session directories directly under [root] (sorted by name); temp and manifest-less dirs are ignored. */
fun ContinuousSessionFormat.sessions(root: File): List<File> =
    root
        .listFiles()
        .orEmpty()
        .filter { isComplete(it) }
        .sortedBy { it.name }

fun ContinuousSessionJson.readManifest(dir: File): ContinuousSessionManifest =
    decodeManifest(File(dir, ContinuousSessionFormat.MANIFEST).readText())

fun ContinuousSessionJson.readFrames(dir: File): List<ContinuousSessionFrame> =
    readLines(File(dir, ContinuousSessionFormat.FRAMES)).map { decodeFrame(it) }

fun ContinuousSessionJson.readSnapshots(dir: File): List<SessionSnapshot> =
    readLines(File(dir, ContinuousSessionFormat.SNAPSHOTS)).map { decodeSnapshot(it) }

/** Story 10.40: the free-order reader's decodes as recorded, or null for a session without `decodes.jsonl`. */
fun ContinuousSessionJson.readDecodes(dir: File): List<SessionDecode>? =
    File(dir, ContinuousSessionFormat.DECODES).takeIf { it.isFile }?.let { file -> readLines(file).map { decodeDecode(it) } }

/** The session's labels, or null when it was never labelled. */
fun ContinuousSessionJson.readLabels(dir: File): ContinuousSessionLabels? =
    File(dir, ContinuousSessionFormat.LABELS).takeIf { it.isFile }?.let { decodeLabels(it.readText()) }

private fun readLines(file: File): List<String> = if (file.isFile) file.readLines().filter { it.isNotBlank() } else emptyList()
