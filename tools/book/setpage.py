"""setpage.py WORK PAGE < blocks.json
Replace a page's blocks with the JSON list on stdin and mark it done.
An item {"keep": K} is replaced by the page's current block K (1-based, as `show` numbers them).
Inside a box's "blocks", {"keep": K} works too. A {"keep": K, "caption": ...} also sets the caption,
and {"keep": K, "area": [...]} sets the crop area.
"""
import json, sys
sys.stdin.reconfigure(encoding="utf-8")
work, n = sys.argv[1], int(sys.argv[2])
f = f"{work}/src/p{n:03d}.json"
page = json.load(open(f, encoding="utf8"))
old = page["blocks"]
new = json.loads(sys.stdin.read())


def res(items):
    out = []
    for x in items:
        if "keep" in x:
            b = dict(old[x["keep"] - 1])
            for k in ("caption", "area", "w"):
                if k in x:
                    b[k] = x[k]
            out.append(b)
        else:
            if x.get("t") == "box":
                x = dict(x, blocks=res(x["blocks"]))
            out.append(x)
    return out


page["blocks"] = res(new)
page.pop("draft", None)
with open(f, "w", encoding="utf8") as o:
    o.write('{"page": %d, "chapter": %s, "blocks": [\n' % (page["page"], json.dumps(page.get("chapter"))))
    o.write(",\n".join(json.dumps(b, ensure_ascii=False) for b in page["blocks"]))
    o.write("\n]}")
for i, b in enumerate(page["blocks"], 1):
    t = b["t"]
    s = b.get("text") or b.get("caption") or b.get("title") or ""
    print(i, t, (str(b.get("area", "")) + " " + s)[:90])
