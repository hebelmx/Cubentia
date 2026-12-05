---
title: 'Sprint Change Proposal: repository copies of Quick Scan recordings keep only the camera preview'
date: 2026-12-05
status: approved
mode: batch
trigger: 'GitHub #498 item issue-415-deferred-debug-recording-full-frame needed a product-owner choice; decided 2026-12-05'
scope: Minor
---

# Sprint Change Proposal: repository copies keep only the camera preview

**Bottom line.** The product owner (hebelmx) decided on 2026-12-05 on the option "protect the repo": the debug Quick Scan recording on the operator's device keeps the exact detector input, so replay of the original is unchanged; the recording also keeps what of each stored image the preview showed; and a copy into the repository blanks everything else, or refuses the images when it cannot do so safely. No new story, no PRD edit.

- **Mode:** Batch, run unattended.
- **Approval:** the product-owner decision of 2026-12-05. The wording of this proposal and of its edits has not had a separate review.
- **Code:** on branch `chore/issue-498-protect-repo-frames`.

## 1. Issue summary

Since GH #415 the continuous detector reads the whole analysis frame, so a recorded model input can hold area the camera preview never showed, and an operator copies curated sessions into the repository. Blanking that area on the device would lose recorded sticker centres and break Story 10.34 image replay (`docs/evidence/gh-498/README.md`, second batch). The decision narrows the protection to what is committed.

## 2. Impact analysis

- **Epics and stories:** Story 10.34 gains a dated annotation on its curated-session and image-replay criteria. No story added, removed or reopened.
- **PRD:** not edited. Release and benchmark builds still persist no frame.
- **Architecture:** AD-9 (Frames) gains the preview region, the blanked repository copy and the committed-image gate.
- **UX:** none.
- **Code:** two optional session fields (`preview` per stored image, `imagesBlankedOutsidePreview` in the manifest, schema 1); `tools/continuous-session-copy.py` (`copy`, `check`); the gate in CI Tier 1 and in `check`; image replay and the state replay report name a blanked copy.
- **Existing fixtures:** no committed session holds an image, so none fails and none is changed or deleted.
- **Sprint status:** `issue-415-deferred-debug-recording-full-frame` done; the unrun device check is a new open action item.
- **Release levels:** unchanged.

## 3. Recommended approach

**Direct adjustment.** Effort low. Risk: the region was proven on synthetic frames in JVM tests only, not on a device.

## 4. Detailed change proposals

Amendments carry the tag `SCP 2026-12-05 po-protect-repo-frames`.

| Document and place | Before | After |
| --- | --- | --- |
| `ARCHITECTURE-SPINE.md`, AD-9 Frames | "an operator copies curated sessions into `Fixtures/continuous/` under a CI-enforced fixture size limit" | Added: the recording keeps the exact input and the preview region; repository copies are blanked outside it or their images refused; a CI gate enforces it; a blanked copy is state-replayable only |
| `epics.md`, Story 10.34 | Curated sessions are copied as they are; image replay runs on any image session | A dated annotation: copies go through the tool; image replay needs the original recording and refuses a blanked copy |

## 5. Implementation handoff

**Minor.** Developer agent: ship the code with these edits. Success: tests show that no input pixel inside a recorded region depends on anything the preview did not show, that the tool refuses images without a region, and that the gate fails an unblanked committed image.
