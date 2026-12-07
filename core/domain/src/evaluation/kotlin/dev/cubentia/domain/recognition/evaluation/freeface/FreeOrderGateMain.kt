package dev.cubentia.domain.recognition.evaluation.freeface

import java.io.File
import kotlin.system.exitProcess

/**
 * `./gradlew :core:domain:scoreFreeOrderSessions --args='ROOT TRUTH.json'` (paths relative to the repository root, or
 * absolute): scores every session under ROOT against the truth file ([FreeOrderGate] documents the file) and prints
 * the Markdown report. Exits 1 when a device fails the pass line, a truth entry cannot be used or no scan was scored,
 * and 2 for a bad command line.
 */
fun main(args: Array<String>) {
    if (args.size != 2) {
        System.err.println("usage: scoreFreeOrderSessions ROOT TRUTH.json")
        exitProcess(2)
    }
    val root = File(args[0])
    val truth = File(args[1])
    if (!root.isDirectory || !truth.isFile) {
        System.err.println("scoreFreeOrderSessions: ${if (!root.isDirectory) "no directory ${root.path}" else "no file ${truth.path}"}")
        exitProcess(2)
    }
    val result = FreeOrderGate.score(root, truth.readText())
    println(FreeOrderGate.markdown(result))
    if (!result.passed) {
        System.err.println("scoreFreeOrderSessions: the gate fails")
        exitProcess(result.exitCode)
    }
}
