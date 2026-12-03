# Reality-check review: AD-10 Color Calibration rows (PO decision 2026-12-03, #501)

- **Date:** 2026-12-03
- **Lens:** every committed statement checked against the code and Room schemas, not asserted.
- **Scope:** the uncommitted spine diff (AD-10 bullet, ER relation, frontmatter date, memlog entry), the uncommitted code diff in `app/src/main/kotlin/dev/cubentia/app/data/` plus its test, and commit `ad8ec5ef`.
- **Not done:** no Gradle run (a build was in progress), so tests were read, not executed. No web research: the amendment adds no technology or version claim. No device check.

## Verdict

**PASS WITH FIXES.** The row mechanics match the code and schemas. Two sentences state a general rule that the code contradicts; reword both before the amendment is committed. No critical finding.

## Findings

### F1 (medium): "the one exception to *rows are never updated*" is false

The new bullet says a calibration save replacing rows in place is "the one exception". Other tables are replaced in place with the same `@Insert(onConflict = OnConflictStrategy.REPLACE)`:

- `PreferencesDao.save` (single row `id = 1`, written by `UpdatePreference`)
- `CheckpointDao.replace` (keyed by `SessionKind`)
- `SessionSnapshotDao.replace` (keyed by `SessionKind`; AD-10 itself describes overwriting writes, including the *ended* snapshot)

The sentence "rows are never updated" was already too broad before this change. The amendment now certifies it as true for everything except calibration, so a builder could conclude that preferences, Checkpoints or snapshots must become append-only.

**Fix:** drop "the one exception", and scope the older sentence, for example: "append-only log rows are never updated; keyed state rows (snapshot, Checkpoint, preferences, calibration) are replaced in place."

### F2 (medium): the reader rule "a scan that never lights the torch" also matches readers that read row 1

The bullet says: "a scan that never lights the torch (Guided 6-face Scan, Quick Check) then reads it; every other reader reads row 1."

In code, two other flows never light the torch during capture and read row 1:

- **Case capture:** `GuidedScanActivity.kt:183` sets `readsLatest` for `caseCorners != null`. `GuidedScanFlow.torchControl` (lines 268-276) lights the torch only in `Continuous` and `Calibration`, and its KDoc names Case capture as having no torch.
- **Quick Scan's face-by-face hand-over:** `quickScanMode` is true, so it reads row 1; the same KDoc says the hand-over has no torch.

So the descriptive clause reads as the selection criterion, and applying it would change two readers. The parenthetical list and "every other reader reads row 1" are correct only if the list is read as closed.

**Fix:** state the readers as a closed list: "the Guided 6-face Scan and Quick Check (full and partial) read the torch-less calibration (`loadTorchless`); Quick Scan including its hand-over, Case capture and the calibration screen read row 1 (`load`)." The same loose phrase is in the KDoc of `CalibrationRepository.loadTorchless` and in the comment at `GuidedScanActivity.kt:182`.

### F3 (low): "Row 2 is the torch-off (or untagged) one" hides that it can be stale

Since the uncommitted code change removes `dropKeptTorchless`, row 2 survives a later torch-less save and then holds an older calibration until the next torch-on save over a torch-less row 1 overwrites it. The next sentence ("read only while row 1 is tagged torch-on") keeps behaviour correct. A builder of a new reader, an export or a "calibrated?" status must not treat the presence of row 2 as meaningful.

**Fix (optional):** "Row 2 holds the torch-off (or untagged) calibration last displaced by a torch-on save; it may be stale and unread."

`ColorCalibrationEntity.KEPT_TORCHLESS_ID` KDoc ("kept while the latest one is tagged torch-on") is now inaccurate for the same reason.

### F4 (low): companion records still describe the deleting behaviour

- `spec-gh-496-501-505-po-followups.md`, deferred item (line 16): cites `CalibrationDao.dropKeptTorchless`, which the uncommitted diff removes. This amendment is what resolves that item.
- Same spec, I/O matrix (line 45): "Torch-off save ... no older kept one remains".
- `sprint-change-proposal-2026-12-03-po-followups-496-501-505.md` line 35: "a torch-off save drops the kept row".

**Fix:** add a dated superseded note (do not rewrite history) and close the deferred item through the normal workflow. The memlog entry does not say that it supersedes the drop-on-torch-off behaviour of `ad8ec5ef`; a follow-up `memlog.py append` could record that.

## Statement-by-statement check

| Statement | Result | Evidence |
| --- | --- | --- |
| Up to two rows in the same table | Confirmed | `color_calibration`, `PRIMARY KEY(id)`, not auto-generated; code writes only ids 1 and 2 |
| No schema change | Confirmed | `git diff main...HEAD -- app/schemas` is empty; database stays at version 11 (`torch_on` is already in `11.json`, absent from `10.json`) |
| Row 1 is the latest saved | Confirmed | `ColorCalibrationEntity.of` always uses `LATEST_ID`; `load()` selects id 1 |
| Torch-off or untagged row copied to row 2 in the same transaction on a torch-on save | Confirmed | `RoomCalibrationRepository.save`: `withWriteTransaction`, `torchOn == true`, `takeIf { it.torchOn != true }`; rollback covered by the updated trigger test |
| Row 2 read only while row 1 is tagged torch-on | Confirmed | `WHERE torch_on IS NOT 1 ORDER BY id LIMIT 1`; row 2 is never tagged torch-on, and cannot exist without row 1 (only a full reset deletes) |
| Guided 6-face Scan and Quick Check read it | Confirmed | `GuidedScanActivity.kt:183-184` (full Quick Check included); `MainActivity.kt:272` (partial) |
| Every other reader reads row 1 | Confirmed | The only other `load()` call is the same line 184 (Quick Scan, calibration, Case capture). See F2 for the wording |
| A save never deletes | Confirmed with the uncommitted diff | `dropKeptTorchless` removed and no remaining reference in `app` or `core`. `REPLACE` replaces by primary key only; the table has no foreign keys or indices. Not true of `ad8ec5ef` alone, so the spine and the code diff must land together |
| Reset erases both | Confirmed | `DELETE FROM color_calibration`; test `onlyTorchOnSavesReadAsNoTorchlessCalibrationAndResetErasesBoth` |
| Writers stay `UpdateCalibration` and `ResetCalibration` | Confirmed | Only these use cases call `save` and `reset` on the port; the copy to row 2 is inside the adapter's `save` |
| The only deletes are the Learner's scoped resets | Confirmed for calibration | Other `clear()` calls (snapshot, Checkpoint) belong to resets; unchanged here |
| "The one exception to *rows are never updated*" | **Wrong** | F1 |
| ER: `LEARNER_PROFILE \|\|--o{ COLOR_CALIBRATION` "up to two" | Acceptable | The cardinality allows zero or more and the label carries the cap. The table has no learner column, as before. No database constraint enforces two |
| Memlog: "no schema change", "writers unchanged", "AD-10 amended and ER diagram updated" | Confirmed | As above |

## Note outside the amendment (not blocking)

AD-10 says "All writes go through one serial writer", but `PersistenceModule` builds `RoomCalibrationRepository(database)` without `SerialWriter`; calibration relies on a Room write transaction. This predates the change and is not critical.
