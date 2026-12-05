# Story 11.4: Recognize case from the Guided 6-face Scan

## 2026-12-04, Lenovo TB128XU, debug build of this branch (merge 1d255c76)

One real cube, scrambled by the product owner into a case of their choice (they named it "Fish"). Library, *Recognize case*, six faces scanned, one sticker corrected in review, accepted.

```
guidedScan run elapsedMs=364912 repromptFaces=0 corrections=1 valid=true outcome=ACCEPTED state=WWWWWWWWWRRRRRRRRBGGGGGGGYYYBBGYYGYYOOOOOOYYOBBBBBBOOR initial=WWWWWWWWWRRWRRRRRBGGGGGGGYYYBBGYYGYYOOOOOOYYOBBBBBBOOR device=Lenovo-TB128XU
recognize run elapsedMs=489 outcome=UNIQUE case=case-oll-37 candidates=- captures=- device=Lenovo-TB128XU
```

- Named: OLL 37 (OLL, Fish), 489 ms after accept.
- Cross-check: the accepted 54-sticker state equals, sticker for sticker, a solved cube (yellow on top) with the inverse of the catalog's OLL 37 Algorithm (`F R' F' R U R U' R'`) applied.
- Not covered: release build, Galaxy S24 FE, a PLL case, the not-at-last-layer and solved results.
