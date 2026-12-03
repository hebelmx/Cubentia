# GH #501: Guided Scan, scan review and picker small fixes and missing tests

15 of the 17 follow-ups of Story 12.18 (post-release follow-ups) pass 2b. Item ids are the `action_items` ids in
`sprint-status.yaml`. All tests are debug JVM or Robolectric tests under `app/src/test` and `app/src/testDebug`.

## Item to evidence

| Item | Change | Named tests |
|------|--------|-------------|
| `ai-b4-deferred-scan-suspects-instruction-suffix` | The suspects instruction ends "Check the outlined sticker(s)." | `ScanReviewScreenTest`: *wrong counts with suspects read a scan reason and name the likely misreads best first*, *wrong counts with exactly one suspect point at the outlined sticker* |
| `issue-270-deferred-decode-rejections-silent` | `decode` reports a rejection reason; the corner detector logs each once per instance | `CornerModelTransformTest`: *the corner detector logs each rejection reason once for its lifetime*, *a rejection log that throws, as Log does off a device, never escapes*; on the emulator `LiteRtCornerDetectorDeviceTest.aRejectionFromLocateReachesTheDetectorLog` |
| `issue-270-deferred-decode-buffer-size-untested` | Test only | `CornerModelTransformTest`: *decode returns null for an output shorter than 15 floats and reads only the first 15 of a longer one* |
| `issue-275-deferred-radio-switch-alignment` | The radio is offset by its own 2dp padding; `Switch` unchanged | `SettingsScreenTest.labelsStartAtTheCloseSettingsTextInsetOnTablet` (measures the drawn circle) |
| `issue-261-deferred-review-calibrate-cancel-style` | Both use `SecondaryButton` | `ScanReviewScreenTest`: *the calibration offer and retake Cancel draw as secondary buttons in the light / dark theme*; the retake test keeps *Cancel* disabled while launching |
| `issue-298-deferred-mismatch-flag-cleared-before-confirm` | Highlight cleared only after a confirm that returns presentation | `PhysicalLessonScreenTest`: `aDoneTheReducerIgnoresKeepsTheAfterMismatchHighlight`, `aMoveKeyTheReducerIgnoresKeepsTheAfterMismatchHighlight` (both fail on the old order); the existing #298 tests cover applied confirms |
| `issue-252-deferred-reached-two-look-redundant-unlock` | A 2-look Stage that is not LOCKED, with the whole Course finished, opens without a write | `AppShellEntryLevelTest`: *a Learn re-placement's Faster last layer opens an already reached 2-look Stage and writes nothing*, *...reached 2-look chooser row opens it and writes nothing*, *...Faster last layer to a LOCKED 2-look Stage still adds its events*, *a 2-look Stage unlocked ahead of an unfinished Course is not reached...* |
| `issue-252-deferred-picker-scan-keeps-progress-note` | The note shows on the picker opened from Learn | `AppShellEntryLevelTest`: *the picker opened from Learn shows the keeps-progress note...*, *...from Welcome shows no keeps-progress note*, *with PLACEMENT off...*; from Placement: `AppShellPlacementTest` check tests |
| `issue-252-deferred-reached-flicker-after-start` | The view model keeps the progress the result showed while the accept saves | `AppShellEntryLevelTest`: *progress refreshing before the Start write is reported saved keeps the suggestion and Start*, *after a failed Start write the result reads live progress again*; `PlacementFlowViewModelTest` shown-progress cases |
| `issue-324-deferred-give-up-check-lands-off-outcome` | Giving up returns to the solved outcome; passing resets the Placement run | `AppShellPlacementTest`: *closing the check...*, *system Back in the check...*, *passing the check opened from the solved outcome's picker...*, *passing the check from a Learn re-placement's solved picker...* |
| `issue-324-deferred-process-death-back-from-picker` | The Placement caller is cleared when the phase is Idle | `AppShellPlacementTest`: *restored after process death with an Idle Placement phase...*, *recreating on the solved outcome's picker keeps it and its Back to the outcome* |
| `issue-325-deferred-close-discard-back-keep-untested` | Test only | `GuidedScanCloseRouteTest`: `*DiscardsFromCloseAndKeepsScanningFromBack` (four callers) |
| `issue-325-deferred-close-during-capture-freeze` | In the plain Guided scan, *Close* and Back are ignored while the freeze holds a result (a retake's and the Quick Scan hand-over's own Back are unchanged) | `GuidedScanCloseRouteTest`: `closeDuringTheLastFaceFreezeIsIgnoredAndTheReviewShows`, `backDuringTheLastFaceFreezeIsIgnoredAndTheReviewShows`, `closeDuringAnEarlierFaceFreezeStillAsks` |
| `issue-313-deferred-compact-200-full-button-stack` | Test only (the layout already fits) | `GuidedScanScreenTest`: *at 200 percent font the fullest button stack stays on one compact screen* (native graphics) |
| `issue-321-deferred-unresolved-rotation-route-test` | Test only | `SolveFromScanRouteTest.reviewCloseWithAnUnresolvedFaceRotationLeavesThatFaceToEnter` (the review is built from synthetic samples; capture is not driven) |

Not touched, both awaiting the product owner: `epic-10-deferred-10-21-guided-scan-uses-torch-on-calibrations`
(Guided Scan and torch calibrations) and `issue-324-deferred-picker-scan-loop-from-placement` (the scan action on the
picker opened from Placement). No feature flag changed.

## Test output

`./gradlew --no-daemon spotlessCheck build :app:assembleDebugAndroidTest` (2026-12-03, JDK 25): BUILD SUCCESSFUL in 4m 7s.

| Test task | Tests | Failures | Skipped |
|-----------|------:|---------:|--------:|
| `:app:testDebugUnitTest` | 1860 | 0 | 7 |
| `:core:application:test` | 526 | 0 | 0 |
| `:core:domain:test` | 1105 | 0 | 0 |
| `:core:solver:test` | 62 | 0 | 0 |

`AppShellSkipCheckTest.imNewSurvivesAFreshProcessWithoutAnyLesson` failed when its class ran alone (also on an
untouched export of the baseline commit `80d625da`) and then twice in the full run on this branch: it asserted on
screens before preferences had loaded off the main thread. It now waits for them; its assertions are unchanged.

## Emulator evidence

Headless `GalaxyS24FE_API36` (1080x2340, density 450, as the physical Galaxy S24 FE), debug build, fresh install.
Screenshots are cropped and halved.

| File | Shows |
|------|-------|
| `emulator-picker-from-learn.png` | The picker opened from Learn carries the keeps-progress note |
| `emulator-picker-from-welcome.png` | The picker opened from Welcome has no note |
| `emulator-settings-phone.png` | The radio circles start at the *Close settings* text edge |
| `emulator-settings-800dp.png` | The same at 800dp width (`wm size 1600x2560`, density 320) |
| `emulator-logcat-corner-rejections.txt` | Both corner detector instrumented tests pass; each rejection reason is logged once |

Not shown on the emulator, and covered by the Robolectric tests above only: the scan review (restyled buttons, the
suspects line), the give-up routes from Placement and the freeze, which all need a cube in front of the camera. No
camera, speed, sound or vibration claim is made.

## Physical device check

2026-12-03, benchmark build of commit `67337302`, installed with `adb install -r` (accepted on both) on the Lenovo
(HA1S28MM) and the Galaxy S24 FE. The app opened, You -> Settings was viewed and closed again; nothing in it was
changed, no cube was confirmed and no Lesson or solve was started. No crash was logged for the app.

| File | Shows |
|------|-------|
| `lenovo-settings.png` | Radio circles start at the *Close settings* text edge (tablet width) |
| `galaxy-settings.png` | The same on the phone |

`font_scale`, `accelerometer_rotation` and `user_rotation` were recorded first. The launch command (`monkey`) left
auto-rotate on at the Lenovo; it was set back to 0. All three read as recorded afterwards on both devices. Screen
timeout and lock were not touched.

Note: the emulator logcat shows two of the five rejection reasons (geometry and presence), each logged once; the other three are covered by JVM tests only.
