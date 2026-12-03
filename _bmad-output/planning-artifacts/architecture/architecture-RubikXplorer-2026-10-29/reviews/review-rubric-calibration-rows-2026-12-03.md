# Rubric review: AD-10 Color Calibration rows amendment (2026-12-03, GH #501)

Lens: rubric walker. Scope: the uncommitted diff of the spine and memlog (AD-10 bullet, ER relation, memlog entry), against commit `ad8ec5ef` plus the uncommitted code diff in `app/src/main/kotlin/dev/cubentia/app/data/`. Static review only; Gradle and tests were not run.

## Verdict

**Changes required (small, wording only).** The storage decision (two rows, same table, replace in place, no delete outside reset, same writers) matches the code and resolves the earlier tension with AD-10 and the ER diagram. The reader half of the Rule does not classify every reader correctly, and the new "one exception" claim is false.

## Findings

### 1. High: the reader rule's criterion contradicts the code for Recognize (and the Quick Scan hand-over)

Rule text: "a scan that never lights the torch (Guided 6-face Scan, Quick Check) then reads it; every other reader reads row 1."

- Recognize (Case capture) also never lights the torch: `GuidedScanFlow.torchControl` returns null for every phase except `Continuous` and `Calibration` ("Case capture, the Guided grid and the hand-over included"), and `torchLit` follows it.
- Yet `GuidedScanActivity` reads row 1 for it: `readsLatest = scan.quickScanMode || scan.calibrationMode || scan.caseCorners != null` -> `load()`.
- The Quick Scan hand-over to the Guided grid also lights no torch and also reads row 1 (round one of the PO decision: the hand-over counts as Quick Scan).

By the criterion, both would read row 2; by "every other reader" outside the parenthesis, row 1. A builder of the level below can follow the Rule and switch Recognize to `loadTorchless()`. This is the divergence the memlog says the change prevents ("readers picking rows differently").

Fix: drop the property-based criterion and enumerate. For example: "`loadTorchless()`: the Guided 6-face Scan (a full Quick Check included) and a partial Quick Check. `load()`: Quick Scan (its Guided hand-over included), calibration and Recognize."

Open point for the PO, not a spine change by itself: Recognize is torch-less but can classify with a torch-on calibration. The recorded decisions leave Recognize unchanged (and `CASE_RECOGNITION` is OFF in the release), so do not alter the code without a decision.

### 2. Medium: the invariant behind the PO decision is not stated

The point of the decision is that the Guided 6-face Scan and a partial Quick Check never use a torch-on calibration. The Rule says only when row 2 "is read". It does not say what those readers get when row 1 is torch-on and no row 2 exists (only torch-on calibrations were ever saved). A reader could fall back to row 1 and still seem to comply. The code and the port KDoc return none (`torch_on IS NOT 1`), so the scan behaves as uncalibrated (a Quick Check may then use the run's start-scan colors).

Fix: add "Those readers never receive a torch-on calibration; with no torch-off or untagged row they get none." Also state that an untagged row counts as torch-off for every part of the rule.

### 3. Medium: "the one exception to *rows are never updated*" is false

`PreferencesDao.save`, `CheckpointDao.replace` and `SessionSnapshotDao.replace` all use `OnConflictStrategy.REPLACE`, and AD-10 itself describes revision-conditional snapshot writes. The "never updated" sentence was already loose (pre-existing), but the amendment now asserts exclusivity, which would make the shipped preference, Checkpoint and snapshot writes violations.

Fix: replace the parenthesis with "(replaced in place, not appended)". Better, if cheap: scope "rows are never updated" to the append-only logs.

### 4. Low: the selection seam is not named, so the Rule is harder to enforce

The Rule speaks of rows 1 and 2 but not of where selection happens. The code puts it behind two `CalibrationRepository` methods, `load()` and `loadTorchless()`. Adding "readers select only through these two port methods; none queries rows itself" makes the rule checkable in review. "Row 1 / Row 2" are primary-key ids (`LATEST_ID`, `KEPT_TORCHLESS_ID`); say "id 1 / id 2".

### 5. Low: row 2 may be stale, which the wording hides

"Row 2 is the torch-off (or untagged) one" holds only while row 1 is torch-on. After a later torch-off save, row 2 keeps an older calibration that stays unread until the next torch-on save over a torch-less row 1 overwrites it. The next sentence ("read only while row 1 is tagged torch-on") keeps behaviour correct, and the code KDoc says it plainly. One clause ("otherwise it may hold an older one") would stop someone treating row 2 as always current, for example in a "has torch-off calibration" check.

The AD-10 *Prevents* line also does not name the new divergence (a torch-on save losing the torch-off calibration; readers picking rows differently). It is only in the memlog.

## Checklist

| Check | Result |
| --- | --- |
| Fixes the real divergence points for the level below | Mostly: storage, writers and delete path yes; reader classification no (1, 2) |
| Amended Rule enforceable and prevents its divergence | Partly (1, 2, 4) |
| Ratifies the code | Storage and write path yes: copy in one transaction, REPLACE on both ids, `dropKeptTorchless` removed, reset deletes all, no schema change. Reader wording no (1) |
| AD-9 | No contradiction: single owner `CalibrationRepository`, writers unchanged, never in `SessionState` or a Checkpoint |
| AD-10 rest | "Only deletes are the Learner's scoped resets" now holds; the Room bullet holds; see 3 for "never updated" |
| Ownership Matrix | Consistent, no change needed |
| ER diagram | Consistent. `||--o{` means zero or more; the label carries the limit of two, which Mermaid cannot express |
| Other diagrams, capability map | Not affected |
| Frontmatter / memlog | `updated` bumped; memlog entry matches the bullet |
| PO decision reconciliation | "Keep both" and "partial Quick Check ignores torch-on" are present (see 2 for the missing none case). Torch on by default from Settings and off from a Guided review are UX defaults, correctly left to `EXPERIENCE.md` and `epics.md` |

## Outside the spine (for the author, not blocking)

- `_bmad-output/implementation-artifacts/spec-gh-496-501-505-po-followups.md` (around line 16) and `_bmad-output/planning-artifacts/sprint-change-proposal-2026-12-03-po-followups-496-501-505.md` (line 35, also "Architecture: not edited") still describe a torch-off save dropping the kept row. The uncommitted code no longer does that. Add a dated note where these are living records.
