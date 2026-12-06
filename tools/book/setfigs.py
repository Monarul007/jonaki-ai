"""setfigs.py WORK PAGE "x0 y0 x1 y1" ... : set exact crops for the page's figures in order (- keeps one)."""
import json, os, sys
work, n, boxes = sys.argv[1], int(sys.argv[2]), sys.argv[3:]
path = f"{work}/src/p{n:03d}.json"
page = json.load(open(path, encoding="utf-8"))
figs = []
def walk(bs):
    for b in bs:
        if b["t"] == "fig": figs.append(b)
        if b["t"] == "box": walk(b["blocks"])
walk(page["blocks"])
assert len(figs) == len(boxes), (len(figs), len(boxes))
for f, s in zip(figs, boxes):
    if s == "-": continue
    f.pop("area", None); f["crop"] = [int(v) for v in s.split()]
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); from autodraft import dump
open(path, "w", encoding="utf-8").write(dump(page))
print("ok", len(figs))
