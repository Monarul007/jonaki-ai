"""
Photo test set: python -I evals/run_photo_set.py [case ids]

Each case runs in a fresh chat (old path, web on) and is saved to evals/results/photo_set_<TAG>/<id>.json
with the answer, "What I read", the tools and the expected answer. Finished cases are kept, so a stopped
run resumes. Mark the answers by hand against "expect": the automatic scorer is rough.

Env: ANDROID_SERIAL, JONAKI_PKG (com.offlinegemma.app for a -PoverRelease build on a phone),
JONAKI_PRIVATE_PHOTOS (folder with the owner's own photos), JONAKI_SLOW (time limits x N on a slow device),
TAG (results folder name).
"""
import json, os, sys, time
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import run_evals as R

spec = json.load(open(os.path.join(HERE, "photo_set.json"), encoding="utf-8"))
OUT = os.path.join(HERE, "results", "photo_set_" + os.environ.get("TAG", "run"))
PNG = os.path.join(OUT, "png")
os.makedirs(PNG, exist_ok=True)
private = os.environ.get("JONAKI_PRIVATE_PHOTOS", "")
only = sys.argv[1:]
uris = {}


def source(page):
    path = spec["pages"][page]
    if path.startswith("private:"):
        return os.path.join(private, path[8:]) if private else None
    return os.path.join(HERE, path)


for case in spec["cases"]:
    if only and case["id"] not in only:
        continue
    if os.path.exists(os.path.join(OUT, case["id"] + ".json")):
        continue
    page = case["page"]
    src = source(page)
    if not src or not os.path.exists(src):
        print(case["id"], "skipped: no", spec["pages"][page], flush=True)
        continue
    if page not in uris:
        png = os.path.join(PNG, page + ".png")
        Image.open(src).convert("RGB").save(png)
        uris[page] = R.push_page("ps_" + page, png)
    t = time.time()
    res = R.run_case({"id": "ps_" + case["id"], "ask": case["ask"], "web": True, "page": page}, {page: uris[page]}, OUT)
    res.update(secs_wall=round(time.time() - t), expect=case["expect"], ask=case["ask"])
    res["what_i_read"] = next((t["result"] for t in res.get("tools", []) if t.get("name") == "page_question"), "")
    with open(os.path.join(OUT, case["id"] + ".json"), "w", encoding="utf-8") as f:
        json.dump(res, f, ensure_ascii=False, indent=1)
    print(case["id"], res["secs_wall"], "s", res.get("error") or "", flush=True)
