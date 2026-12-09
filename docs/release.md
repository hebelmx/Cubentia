# Pilot release runbook

Cubentia uses package `com.exxerpro.cubentia`, a PKCS12 upload keystore and Play App Signing.
Keep signing material outside version control. See [keys](../keys/README.md).

## Prepare Play and GitHub

1. Create the Cubentia app in the verified ExxerPro organization Play Console account with the exact package above. Complete required app declarations, including data safety: no data collected, and the required testing-track setup. From 0.11.0 the release declares `CAMERA` as its only runtime permission (no `INTERNET`); camera frames are read on the device and never stored or sent, so the Data safety answer stays "No data collected" (see [first-publish section 2](play-first-publish.md#2-complete-app-content)).
2. Create a PKCS12 upload keystore, back it up with its passwords in a password manager, and grant a Google Play Android Developer API service account access to release this app to testing tracks.
3. Configure these GitHub Actions secrets: `UPLOAD_KEYSTORE_BASE64` (base64 of the PKCS12 file), `UPLOAD_KEYSTORE_PASSWORD`, `UPLOAD_KEY_ALIAS`, `UPLOAD_KEY_PASSWORD`, `PLAY_SERVICE_ACCOUNT_JSON` (the service account JSON itself).
4. Leave repository variable `PLAY_RELEASE_STATUS` unset for the first release; the default is `draft`. Only `draft` and `completed` are accepted. A workflow-dispatch `release_status` overrides the variable.

## Build and first upload

Push a unique, signed `vX.Y.Z` release tag, for example `v0.9.1`. This is an operator action. Every tag is cut from `main` after the change has merged; pilot builds use `0.x.y` and `1.0.0` is kept for the public launch. Sign every tag with GPG or with SSH (`gpg.format=ssh`), using a key registered on GitHub as a signing key. Run `git tag -s vX.Y.Z -m "<message>"`, then `git tag -v vX.Y.Z` to check the signature, then `git push origin vX.Y.Z`. The workflow doesn't check signatures, so this is the operator's job. Manual dispatch must also select a `vX.Y.Z` tag, not a branch. Ensure the workflow run number exceeds all version codes already uploaded to Play; Play never reuses a version code. A rerun of the same run retains its code, so create a new run if that code was already uploaded.

A first job rejects a branch ref, a tag that is not `vX.Y.Z` and a status other than `draft` or `completed` (`.github/scripts/validate-release-inputs.sh`). The workflow then runs the instrumentation/UI/renderer-sync suite on a hosted API 34 x86_64 emulator through `.github/scripts/run-instrumentation.sh`: every androidTest class except `KeyFlowRotationTest` in one `connectedDebugAndroidTest` pass, then the Key Flow rotation suite through `tools/run-keyflow-rotation.sh`, which clears the app before each method (Story 12.2). The Key Flow suite runs offline (`OFFLINE=1`, Story 12.3): the tool turns airplane mode on, every flow checks that it sees it on before it starts, and the tool restores airplane mode afterwards. Any failing method fails the release. The same job then runs the sticker-detector class `LiteRtStickerCenterDetectorDeviceTest` against the R8-shrunk, debug-signed `cornerR8` build through `.github/scripts/run-cornerr8-instrumentation.sh` (GH #500): the script pushes the three tuning stills as lossless PNG (pinned Pillow), and fails on any failed, skipped or missing case. Alongside it, a `build` job runs `./gradlew -p build-logic test` and `spotlessCheck build :app:bundleRelease :app:checkReleaseSize`. It signs the R8/resource-shrunk AAB, sets versionCode to the workflow run number and versionName to the tag without `v`, and archives the AAB, R8 mapping and size report, plus the universal APK that `checkReleaseSize` builds from that signed AAB. A `smoke` job installs that release APK on the same hosted API 34 x86_64 emulator through `.github/scripts/release-apk-smoke.sh`: it launches the launcher activity, waits for it to resume, checks that the first screen shows "Welcome to Cubentia", holds 10 s, and fails if the process dies, the activity stops being resumed, or logcat shows a FATAL EXCEPTION, native crash or ANR for the package; on failure it archives logcat. Only when both the instrumentation and smoke jobs pass does the `upload` job send the archived AAB to the internal track with the mapping. The instrumentation suite tests the debug build, apart from the sticker-detector class on `cornerR8`, which keeps all `dev.cubentia`, `kotlin` and `kotlinx` classes for the test APK and so proves only that LiteRT survives the shipped keep rules; the smoke is the only check that runs the shrunk release build itself before it reaches Play. Pull-request CI (job `app-release-checks`) also runs release lint, the release and benchmark 16 KB library alignment checks and the release unit tests (`-Pcubentia.releaseUnitTests=true :app:testReleaseUnitTest`; the property adds a test activity to release, so never use it to build an artifact). The script also takes an `.aab` plus signing variables and builds the universal APK with pinned, checksum-verified bundletool, for a local check against a device (`ANDROID_SERIAL`); it refuses to run if the package is already installed, because it uninstalls the app at the end. Secrets reach Gradle as `-P` properties from step environment variables (Gradle does not map `ORG_GRADLE_PROJECT_` names that contain dots), and the temporary keystore is removed even on failure.

For the first upload, keep status `draft`. The PO accepts Play App Signing and completes/rolls out the draft by hand in Play Console. The first tag, `v0.9.0` (run 43358827489, versionCode 1), showed that the API accepts a draft upload for this never-published app. *Historical, skip it:* a package that has never received an upload may need bootstrapping, where you upload the signed AAB artifact by hand in Console. Cubentia doesn't need this any more. Do not retry an already consumed version code. Set `PLAY_RELEASE_STATUS=completed` only after the closed-testing review is approved and the app no longer shows as a draft. Follow [the first-publish checklist](play-first-publish.md), section 5, which also covers a "changes cannot be sent for review automatically" failure. `completed` affects only the internal track; promotion remains manual.

## Point the website at the release

The site repo `hebelmx/cubentia-site` checks the public privacy policy against `docs/privacy-facts.json` at the release tag named by its `APP_REF` repository variable. Keep `APP_REF` at `main` until the first tag that contains `docs/privacy-facts.json`; `v0.9.0` predates it.

A release that declares `CAMERA` exports privacy facts schema 2 (`"schemaVersion": 2` and `"cameraFramesLeaveDevice": false`). The site check matches the facts exactly, so a policy page that states the camera fails against facts without it, and the other way round. It reads the facts from the app repository at `APP_REF` with a token-free sparse checkout, so the app repository must be public before the site check can pass.

Before the first such release (0.11.0), the PO runs a pre-publication scan of the app repository (secrets, keystores, tester data and personal details across the whole history) and then makes the app repository public. Until both are done, the site check cannot read the facts and stays red.

For any release whose privacy facts change (0.11.0 is the first), keep this order:

1. Merge the app PR that changes the facts (for 0.11.0: raises the camera flags and regenerates `docs/privacy-facts.json`).
2. Set `APP_REF` to `main`: `gh variable set APP_REF --body main -R hebelmx/cubentia-site`. The site's scheduled check fails from here until step 3 merges.
3. Merge the site PR that states the new facts (for 0.11.0, the camera sentences) with a new effective date. Its check now passes against `main`.
4. Push the signed `vX.Y.Z` tag (only after a green local Key Flow run on an emulator).
5. Once the tag's release workflow run has passed, run `gh variable set APP_REF --body vX.Y.Z -R hebelmx/cubentia-site`, then re-run the site's Pages workflow so the check and the published page use that tag.

For a release whose facts do not change, only steps 4 and 5 apply.

## v1.0.0 tag checklist

For the PO, who pushes the tag; Claude prepares and records. Facts come from `.github/workflows/release.yml`, `.github/scripts/`, `tools/run-keyflow-rotation.sh` and this runbook; the gate status is in [release-gates-v1.0.md](release-gates-v1.0.md). Tagging uploads to the **internal** track only (status `draft` unless `PLAY_RELEASE_STATUS` is `completed`); it does not publish. `1.0.0` is kept for the public launch (see [Build and first upload](#build-and-first-upload)), so tag it only when the build is meant to be the production candidate.

**Preconditions**

1. Everything that should ship is merged on `main`. On 2026-12-06 PRs #570 and #571 are open and not part of this refresh; decide to merge or leave them out before tagging, so the Key Flow run and the device checks use the final build.
2. CI is green on the `main` head (job `Build and gates`): `gh run list --branch main -L 3`.
3. `docs/privacy-facts.json` and `gradle/libs.versions.toml` are unchanged since `v0.11.1`, and the only manifest change is the deleted corner-variant manifest (#559), which held only `tools:node="remove"` lines (checked on 2026-12-06 with `git diff v0.11.1 HEAD`; `checkReleaseMergedManifest` also runs in CI), so only steps 4 and 5 of [Point the website at the release](#point-the-website-at-the-release) apply; re-check with the same command at tag time.
4. [The store listing for 1.0.0](store/listing-1.0.0.md) is ready to paste, and its owner decisions are made.
5. The gate gaps in [release-gates-v1.0.md](release-gates-v1.0.md) are closed or waived in writing by the PO. They gate promotion to production, not the tag push, but a tag that is not a candidate wastes a versionCode.

**Before pushing the tag**

```sh
export JAVA_HOME=/usr/lib/jvm/java-25-openjdk-amd64 ANDROID_HOME=$HOME/Android/Sdk
git switch main && git pull --ff-only
./gradlew spotlessCheck build && ./gradlew -p build-logic test
# Key Flow suite on an emulator (the CI emulator is API 34; GalaxyTabS7FE_API34 matches it, see docs/emulators.md)
emulator -avd GalaxyTabS7FE_API34 -no-window -no-audio -no-snapshot-save &
adb wait-for-device shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
OFFLINE=1 EVIDENCE_DIR=/tmp/keyflow-v1.0.0 bash tools/run-keyflow-rotation.sh emulator-5554 v1.0.0
cat /tmp/keyflow-v1.0.0/v1.0.0/summary.txt   # every line must end in " pass"
```

The Key Flow run is required before the tag (step 4 of the website order above; action item `issue-519-deferred-keyflow-talkback-ux-doc`): flows 3 and 6 rotate the Solve tab. An absolute `EVIDENCE_DIR` keeps the logs out of the repository; a failing run blocks the tag. Never run it on a physical device. The release workflow runs the same suite on its own emulator (`.github/scripts/run-instrumentation.sh`), so a local pass is a pre-check, not a replacement.

**Tag and push** (`validate-release-inputs.sh` accepts only a tag shaped `vX.Y.Z` and a status of `draft` or `completed`)

```sh
git tag -s v1.0.0 -m "Cubentia 1.0.0"
git tag -v v1.0.0          # check the signature; the workflow does not
git push origin v1.0.0
```

**What the run does and how to check it.** Workflow `Release pilot`: `validate`, then `instrumentation` (all androidTest classes except `KeyFlowRotationTest`, then the Key Flow suite offline, then `LiteRtStickerCenterDetectorDeviceTest` on the `cornerR8` build) and `build` (build-logic tests, `spotlessCheck build :app:bundleRelease :app:checkReleaseSize`, signing), then `smoke` (the signed release APK launches and shows "Welcome to Cubentia"), then `upload` to the internal track with the R8 mapping. The version comes from the run: **versionName = `1.0.0`** (the tag without `v`) and **versionCode = the workflow run number**. The Release pilot runs so far are numbers 1 to 7 (`v0.12.1` was 7), so the next is expected to be **8**; confirm with `gh run list --workflow "Release pilot" -L 3` before the push (the Gradle defaults, 1 and `0.1.0`, apply only to local builds). Check the run with `gh run list --workflow "Release pilot" -L 3` and `gh run watch <run-id>`; all of `instrumentation`, `build`, `smoke` and `upload` must be green. Link the green run in the Gate 3 table of [release-gates-v1.0.md](release-gates-v1.0.md) and confirm in Play Console that version 1.0.0 with that versionCode is on the internal track.

**Watch the `cornerR8` step.** It is the second command of the emulator step in the `instrumentation` job (`.github/scripts/run-cornerr8-instrumentation.sh`, GH #500) and has never run on GitHub (action item `issue-500-deferred-release-cornerr8-step-unproven`). It needs the pinned Pillow venv the job installs and fails on any failed, skipped or missing case. If it fails for a reason that is not the app, the `upload` job is skipped, nothing reaches Play, and the fix goes through a PR as with the failed `v0.10.0` run (history in [release-gates-v1.0.md](release-gates-v1.0.md#the-v0100-release-run-history)).

**After the run is green**

1. `gh variable set APP_REF --body v1.0.0 -R hebelmx/cubentia-site`, then re-run the site's Pages workflow (website order step 5).
2. In Play Console, roll out the internal draft by hand ([first-publish section 1](play-first-publish.md#1-roll-out-internal-testing)), install it on a reference device, then promote it to closed testing (section 4) and update the listing from [listing-1.0.0.md](store/listing-1.0.0.md). Re-confirm Data safety.
3. Do the PO steps under [Before production](#before-production) for this versionCode (Android vitals, Data safety, offline on a device) and record them in [docs/evidence/12-3/README.md](evidence/12-3/README.md).
4. Promote from closed testing to **production** by hand in Play Console, only after every gate in [release-gates-v1.0.md](release-gates-v1.0.md) is Pass or waived in writing. Nothing in CI promotes to production. *Not confirmed from the repository:* the Play Console menu path for production, and whether to use a staged rollout percentage (the repo documents neither; decide in Console).

**Rollback**

- Run fails before `upload`: nothing reached Play. Delete the tag (`git tag -d v1.0.0` and `git push origin :refs/tags/v1.0.0`, the way the failed `v0.10.0` tag was removed), fix through a PR, and push a fresh signed tag. Never move a tag; the failed run still used its run number, so the next versionCode is higher, which Play accepts.
- Build already uploaded, not yet in production: do not promote it. Play never reuses a versionCode and a rerun of the same run keeps its code, so ship the fix as a new tag (for example `v1.0.1`, new run, new versionCode) and promote that one.
- Already in production: the repository documents no rollback procedure. The path it supports is a new fixed tag and a new rollout; whether Play Console can halt or roll back a release is *not confirmed here*, check in Console.

## Case recognition in releases after 0.11.1

Story 10.11 run 2 (PO decision 2026-12-04, "build it, but no beta label") raises `CASE_RECOGNITION` to GA for the next release after 0.11.1; its version and tag are not yet chosen. *Recognize case* in the Library opens the Guided 6-face Scan; no corner model ships. The privacy facts are unchanged (`CAMERA` only, no `INTERNET`), so only steps 4 and 5 of [Point the website at the release](#point-the-website-at-the-release) apply; check that the published privacy page's wording still covers it. Owed before open testing: a check of this entry point on a device with the release build (PRD gate 6: it is unproven there), [the listing draft](store/listing-next-recognize-case.md) (folded into [the 1.0.0 listing](store/listing-1.0.0.md)), and re-confirming Data safety.

## Closed-testing pilot

Create a Google Group for the approximately eight consenting beginner testers and add it to the closed-testing track's tester list. Promote the verified internal release to closed testing in Play Console, review and roll it out, then share that track's opt-in link with the group. Testers must join the group and opt in with the same Google account used in Play. Allow Play processing time. Confirm that a pilot tester can install the expected version, and record the version and date in issue #127: real pilot access is a human check, not proved by a successful CI upload.

**Open testing (0.11.0).** The PO may promote a verified build to open testing by hand in Play Console (**Test and release → Testing → Open testing**, then **Promote release** from internal or closed testing). Before promoting 0.11.0, install it from the internal track and check the Guided Scan (*Scan my cube* on the Solve tab), Placement, Quick Scan (BETA) and Quick Check on a reference device ([first-publish section 6](play-first-publish.md#6-promote-0110-to-open-testing)). Open testing goes through Google's review and anyone with the link can install the build, so the store listing must name each camera feature, with "(beta)" for Quick Scan and Placement (draft: [docs/store/listing-0.11.0.md](store/listing-0.11.0.md)). Nothing in CI uploads to or promotes to open testing.

Use the [pilot session protocol](pilot-session-protocol.md). Keep observations outside the app. Record build/version, installation confirmation and issues; triage severity 1–2 issues for fixes before production. Android vitals review belongs to release readiness: see [Before production](#before-production).

## Before production

Do these PO steps before promoting a build to production (Story 12.3; NFR-5, NFR-8, NFR-9, AD-16). Record each one's date, numbers and versionCode in [docs/evidence/12-3/README.md](evidence/12-3/README.md), in the PO items table.

1. **Android vitals.** Android vitals is the only field signal; the app has no crash SDK or analytics. In Play Console, open **Monitor and improve > Android vitals > Overview** for the closed-testing build's versionCode (filter by app version), over a period with real pilot sessions. Android vitals shows a *user-perceived crash rate* and a *user-perceived ANR rate*, not crash-free sessions. Both are shares of daily active users who had at least one such event, not shares of sessions, so they only approximate NFR-9: read the target of at least 99.5% crash-free sessions as a user-perceived crash rate of at most 0.5% for the build. With about eight pilot testers one crashing tester on one day moves the rate a lot, so also record the crash and ANR counts from **Crashes and ANRs**. Check that, and that both rates are below Play's overall bad-behavior thresholds as documented (user-perceived crash rate 1.09%, user-perceived ANR rate 0.47%); confirm those thresholds in Console on the review date. Record both rates, the thresholds shown, the date and the versionCode. If vitals show too little data, record that: it is not a pass, and promoting without one is a PO decision recorded in the same table. A failure blocks production: fix, ship a new closed-testing build, and read again.
2. **Data safety.** In **Policy and programs > App content > Data safety**, confirm the form declares that the app collects and shares no user data (answer No to collecting or sharing any required user data type; answers in [first-publish section 2](play-first-publish.md#2-complete-app-content)), and that it is saved against the registered privacy-policy URL (Story 13.6). Record the date.
3. **Offline on a device.** Install the release build fresh from the internal or closed track on a reference device, turn on airplane mode, and run the Course, the Library, cube entry and a solve, including a cold start and a resume. Record the device, versionCode, date and result. CI already runs the Key Flow suite offline on an emulator for every release tag, but with the debug build.

## Local checks and size method

With no signing properties, `build` and `assembleRelease` remain unsigned. Signing requires all four properties: `cubentia.signing.storeFile`, `cubentia.signing.storePassword`, `cubentia.signing.keyAlias`, `cubentia.signing.keyPassword`. Optional `cubentia.versionCode` must be 1–2,100,000,000 and `cubentia.versionName` must be `X.Y.Z`. Never put real passwords in shell history.

Run `./gradlew :app:checkReleaseSize` to build the release bundle and its universal APK. The report is `app/build/reports/cubentia/release-size.txt`. Installed-size estimate = APK bytes + 3 × uncompressed dex bytes + 153,600 bytes app data. It budgets a vdex copy and compiled odex/art, using the [Story 3.8 device evidence](pruning-tables.md). It reports AAB bytes separately, estimated installed bytes, the 30,000,000-byte budget and headroom, and fails unless the estimate is strictly below the budget (NFR-11: < 30 MB). This conservative estimate is not a device measurement. Every PR and release runs it separately; `build` does not depend on bundle, size checking or a device. Local instrumentation must target an emulator explicitly, never a connected physical device.
