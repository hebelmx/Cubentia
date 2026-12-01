"""Smoke test for the pure box maths in crop-videos.py: python3 tools/test_crop_videos.py"""

import importlib.util
from pathlib import Path

spec = importlib.util.spec_from_file_location("crop_videos", Path(__file__).with_name("crop-videos.py"))
cv = importlib.util.module_from_spec(spec)
spec.loader.exec_module(cv)

assert cv.union_box([]) is None
assert cv.union_box([(10, 20, 30, 40), (5, 25, 35, 38)]) == (5, 20, 35, 40)

# 100x100 box, 30% padding -> 30 px each side, even sizes and offsets
assert cv.pad_to_crop((200, 200, 300, 300), 0.3, 1280, 720) == (160, 160, 170, 170)
# clamped at the frame edge, never outside it
w, h, x, y = cv.pad_to_crop((5, 5, 105, 105), 0.3, 120, 120)
assert (x, y) == (0, 0) and x + w <= 120 and y + h <= 120, (w, h, x, y)
# odd values come out even
w, h, x, y = cv.pad_to_crop((11, 13, 90, 77), 0.1, 1001, 801)
assert w % 2 == 0 and h % 2 == 0 and x % 2 == 0 and y % 2 == 0
print("ok")
