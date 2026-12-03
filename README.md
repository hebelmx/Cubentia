# Cubentia

[![CI](https://github.com/hebelmx/Cubentia/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/hebelmx/Cubentia/actions/workflows/ci.yml)
[![Coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fhebelmx%2FCubentia%2Fbadges%2Fcoverage.json)](#quality-gates)
[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white)
![Offline](https://img.shields.io/badge/works-offline-blue)
![No analytics](https://img.shields.io/badge/analytics-none-blue)

An Android app that teaches complete beginners to solve a 3×3 cube. It is a tutor with a solver inside it: it explains each step, checks what you did, and helps when you get stuck. You can practice on a virtual cube on screen or follow along with a real cube in your hands.

> Learn to solve the cube, not just follow a solution.

**Website:** <https://hebelmx.github.io/cubentia-site/> · **Privacy policy:** <https://hebelmx.github.io/cubentia-site/privacy/> · **Architecture:** [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)

<table>
  <tr>
    <td><img src="docs/store/screenshots/phone/02-lesson.png" width="170" alt="A Lesson with the 3D cube, the move buttons and the step text"></td>
    <td><img src="docs/store/screenshots/phone/03-solve.png" width="170" alt="The Solve tab with a scrambled virtual cube and the ways to enter your own cube"></td>
    <td><img src="docs/store/screenshots/phone/04-solution-playback.png" width="170" alt="Solution Playback with the 3D cube, the move strip and the speed controls"></td>
    <td><img src="docs/store/screenshots/phone/06-library.png" width="170" alt="The Library of last-layer Algorithms"></td>
    <td><img src="docs/store/video/readme-playback.gif" width="170" alt="Solution Playback turning the cube move by move"></td>
  </tr>
</table>

More screenshots, phone and tablet, are in [`docs/store/screenshots/`](docs/store/screenshots/); watch the [promo video on YouTube](https://www.youtube.com/watch?v=Ik1KcAefNMU) (the cuts are in [`docs/store/video/`](docs/store/video/)).

## What it does

- **A Course of seven Stages** from a scrambled cube to your first solve, with a 2-look last layer, hints when you are stuck and a way back after a wrong turn.
- **Your own cube:** enter its colors by hand, or scan it with the camera. Cubentia then shows the solution move by move, in 3D or on a 2D net, at the speed you pick.
- **A real cube in your hands:** switch to Physical mode and follow along. Quick Check uses the camera to compare your real cube with the app.
- **A Library of 78 last-layer Algorithms** with recognition diagrams and demonstrations.
- **Accessible by design:** color-blind letters and patterns on every sticker, a button for every gesture, a screen-reader description of the cube.
- **Private by design:** no account, no ads, no analytics, no internet permission. The camera is the only permission, and only when you choose to scan. Camera images are never saved or sent.

Quick Scan and Placement (which find your cube or your place in the Course with the camera) are **beta**.

## How it is built

Cubentia keeps the cube's rules in pure Kotlin and puts Android around them.

| Module | What it holds |
| --- | --- |
| `:core:domain` | The cube model, notation, lesson content, the tutor, recognition and playback logic. No Android. |
| `:core:solver` | A clean-room Kociemba two-phase solver (no third-party solver code). |
| `:core:application` | The use cases, the ports and the `LearningSession` reducer, the one state owner for the whole app. |
| `:app` | The Android shell: Jetpack Compose screens, the session host, an OpenGL ES 3D cube renderer, CameraX and Room. |
| `build-logic` | The build rules that enforce the architecture, privacy and size limits. |

The app tracks three cubes (the virtual cube, the cube the tutor expects, and the real cube it only knows about when you tell it or the camera sees it) and never claims more than it knows. [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) explains the design and the decisions behind it.

## Quality gates

Every pull request runs these checks in [CI](.github/workflows/ci.yml), and `main` must stay green:

- Spotless and ktlint formatting, Android lint (including accessibility), and the unit tests.
- Property-based tests for the cube mathematics (a move followed by its inverse restores the state, and so on) and verification of all 78 Algorithms.
- Line coverage gates with Kover: at least 80% on the pure modules and 90% on the cube package. The coverage badge above is the combined line coverage of `:core:domain`, `:core:solver` and `:core:application`, updated on every push to `main`.
- Build rules for module boundaries, the manifest (no `INTERNET` permission, no backup) and a denylist of analytics, ads and crash SDKs.
- R8 release build checks and an APK size budget. Frame-timing benchmarks (Macrobenchmark) and device tests run on demand on real phones and tablets.
- Conventional Commits history.

## Build and run

You need JDK 17 or newer for Gradle (the code targets Java 17 bytecode) and the Android SDK (compileSdk 37, minSdk 29).

```sh
export JAVA_HOME=/path/to/jdk-25 ANDROID_HOME=$HOME/Android/Sdk
./gradlew spotlessCheck build        # what CI gates: compile, lint, tests, coverage, policy checks
./gradlew :app:installDebug          # install the debug build on a connected device or emulator
```

## Status

Cubentia is in beta and is released through Google Play testing tracks (version 0.11.x). Quick Scan and Placement are marked beta in the app. Releases are signed `vX.Y.Z` tags built by [`release.yml`](.github/workflows/release.yml); the runbook is in [`docs/release.md`](docs/release.md).

The product requirements, architecture decisions and epics were developed with the [BMAD Method](https://github.com/bmad-code-org/bmad-method); their outputs are in `_bmad-output/`. They keep the early codename "RubikXplorer" as a historical record.

## License

Cubentia is free software, licensed under the [GNU General Public License v3.0](LICENSE). Third-party libraries keep their own licenses. The solver in `:core:solver` is a clean-room implementation.
