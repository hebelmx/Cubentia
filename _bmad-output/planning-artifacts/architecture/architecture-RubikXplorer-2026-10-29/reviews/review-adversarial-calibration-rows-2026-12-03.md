# Adversarial review: AD-10 Color Calibration rows amendment (2026-12-03)

**Verdict: PASS WITH FIXES.** The storage shape (two rows, one table, copy inside the save transaction, one delete path) matches the as-built code and holds up. The read rule does not: two units can each obey the text and pick different calibrations. Two wording edits to the new AD-10 bullet close both high findings; no code change is implied.

Scope: the uncommitted diff of the spine and memlog, checked against `CalibrationDao.kt`, `RoomCalibrationRepository.kt`, their uncommitted diff, commit `ad8ec5ef` and the callers. Static reading only; no Gradle, no device.

## What survived attack

- **Two writers or two delete paths:** closed. "Saves replace rows in place and never delete; the only delete stays the calibration reset, which erases both" matches the DAO (`reset()` is the only `DELETE` on `color_calibration`).
- **Torn state:** closed. Copy and replace share one write transaction; `loadTorchless` is a single query.
- **Stale row 2 resurfacing:** closed as long as every save goes through the rule. While row 1 is torch-less, row 2 is not read, and the next torch-on save over it overwrites row 2 before it becomes readable.
- **Schema clash:** none. No column or migration; the key stays the integer id.

## Findings

### H1 (high): the reader predicate and the reader list disagree

Text: "a scan that never lights the torch (Guided 6-face Scan, Quick Check) then reads it; every other reader reads row 1."

Case capture (Recognize) never lights the torch either: `GuidedScanFlow.torchControl` returns null in every phase except the continuous Quick Scan and calibration, and its comment names Case capture, the Guided grid and the hand-over. The Quick Scan hand-over's Guided grid never lights it too.

- **Unit A** (Case capture or hand-over work) applies the predicate: it never lights the torch, so it calls `loadTorchless()`.
- **Unit B** treats the parenthesis as the closed list: it calls `load()`.

Both obey AD-10. With a torch-on row 1, they classify the same cube against different centres. The code is B (`GuidedScanActivity.kt:183`: Quick Scan, calibration and Case capture read the latest; the follow-up spec says not to change which calibration Quick Scan or Case capture reads). The `CalibrationRepository.loadTorchless` KDoc repeats the same predicate. It gets sharper because a first calibration from Case capture starts with the default torch (on) and is then read by a scan with no torch.

**Fix:** drop the predicate and make the list closed. For example: "The Guided 6-face Scan (a full Quick Check included) and the partial Quick Check read the torch-less calibration (`loadTorchless`); Quick Scan (its hand-over included), Case capture and the calibration screen read the latest (`load`), torch-on or not. A new reader of the torch-less one is named here."

### H2 (high): the case with no kept row is undefined, and the underlying rule is not stated

The bullet says when row 2 is read, not what a Guided Scan or Quick Check gets when row 1 is torch-on and row 2 does not exist (only torch-on calibrations saved: the default from Settings on a device with a flash). The decision these readers rest on, "never use a torch-on calibration" (#501), is nowhere in AD-10.

- **Unit A** reads "row 2 if present, else row 1" and feeds the torch-on calibration to the Guided Scan.
- **Unit B** returns none and runs uncalibrated.

The port KDoc, the DAO query (`torch_on IS NOT 1`) and `epics.md` (Story 10.4 amendment) all say B.

**Fix:** add "These readers never use a torch-on calibration: with row 1 torch-on and no row 2 they have none and behave as uncalibrated. An untagged row counts as torch-off."

### M1 (medium): "the one exception to *rows are never updated*" is not true

`CheckpointDao`, `SessionSnapshotDao` and `PreferencesDao` also write with `OnConflictStrategy.REPLACE`, and AD-10 itself requires revision-conditional snapshot writes. The older sentence was already loose; the new parenthesis turns it into an exclusive claim. A unit that believes it would make preferences, checkpoints or snapshots insert-only (new rows, "latest wins" reads, a different data shape), while the existing units replace in place.

**Fix:** delete "(the one exception to *rows are never updated*)", or scope the older sentence to the append-only logs and say that current-value rows (snapshot, checkpoint, preferences, calibration) are replaced in place.

### M2 (medium): the owner of the retention and selection rules is not named

"The writers stay `UpdateCalibration` and `ResetCalibration`", but neither knows about two rows. The copy and the selection live in the `:app` Room adapter (`save`, `loadTorchless`), and the spine never names the second port read.

- A unit may implement retention in `UpdateCalibration` (read, then two port writes: not one transaction at port level), another in the adapter.
- A reader may call `load()` and filter on `torchOn` itself, which silently loses the kept row. A second selection already exists in memory: `GuidedScanFlow.guidedCalibration(saved) ?: saved` after a save from a Guided review. It gives the same answer as the repository today when the opening load succeeded.
- Fakes already differ: `CalibrationViewModelTest.kt:64` implements `loadTorchless()` as `load()`, which is not the contract (test code only).

**Fix:** "`CalibrationRepository` owns both rules: `save` retains, `load` and `loadTorchless` select. No caller reads a row by id or derives the torch-less calibration from `load()`."

### L1 (low): "Row 2 is the torch-off (or untagged) one" overstates the content

After a torch-less save over a torch-on one, row 2 holds an older calibration, not "the" torch-off one. The read condition protects behaviour, but a row count, an export or an "is calibrated" display could treat row 2 as live. "Row 1" and "row 2" should also be said to be primary key ids 1 and 2, not insertion order. The ER label "has up to two" is acceptable (Mermaid `o{` cannot express the bound).

### L2 (low): records now contradict the amendment

- `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md:35` still says "a torch-off save drops the kept row". The uncommitted code removes that drop.
- `spec-gh-496-501-505-po-followups.md` frontmatter deferral still cites `CalibrationDao.dropKeptTorchless`, which no longer exists, and its I/O matrix line 45 says "no older kept one remains"; `docs/evidence/gh-po-2026-12-03/README.md:111` says the same. Under AD-10 an older row remains, unread.

**Fix:** dated supersede notes, and mark the deferral resolved, through the owning workflows.

### L3 (low): reach of the new rule

AD-10's **Binds** list (FR-12, FR-17, FR-19, FR-20, FR-27, NFR-6) has no calibration requirement (FR-24), and the capability map sends FR-21..FR-24 to AD-9, AD-2, AD-17, AD-18, not AD-10. A unit building a scan reader can miss the read rule. AD-9's "Color Calibration" bullet is where it would look; add "rows and who reads which: AD-10" there, or add FR-24 to AD-10's Binds and AD-10 to the map row.
