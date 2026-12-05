"""Proofread a drafted page source by small edits instead of rewriting it.

  python -I -X utf8 tools/book/fixpage.py WORK_DIR show 59        numbered blocks of src/p059.json
  python -I -X utf8 tools/book/fixpage.py WORK_DIR fix 59 < ops    apply edits, drop the "draft" mark

Edits, one per line. K, L are block numbers as `show` prints them (the draft's own numbering, so
every edit refers to the page as shown, whatever the order):
  d K[,K-L...]        delete blocks
  l K-L / o K-L       make blocks K..L one bullet / numbered list (their texts become the items)
  sp K text           split block K after `text` into two blocks of the same type (before l/o)
  b K {json}|[json]   replace block K by one block or several
  i K {json}|[json]   insert before block K
  a {json}|[json]     append at the end
  j K                 join block K+1's text onto block K (a paragraph broken by a figure or column)
  t K h2|h3|p|eq      change a block's type (text kept)
  c K caption         set a figure's caption
  f K x0 y0 x1 y1     set a figure's loose area (300-dpi pixels); `F` sets an exact crop instead
  w K 0.6             set a figure's width share
  x K-L kind | title  put blocks K..L in a box (kind: outcomes, activity, experiment, info, note,
                      example, exercise)
  s old => new        replace text everywhere on the page (after the edits above)
  ok                  only drop the draft mark
Any edit that does not apply stops the run; the page is then left unchanged.
"""
import json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from autodraft import dump  # noqa: E402


def fail(msg):
    sys.exit("fixpage: " + msg)


def parse_blocks(s):
    v = json.loads(s)
    return v if isinstance(v, list) else [v]


def show(page):
    for k, b in enumerate(page["blocks"], 1):
        t = b["t"]
        if t == "fig":
            print(f"{k} fig {b.get('area') or b.get('crop')} w={b.get('w')} | {b.get('caption', '')}")
        elif t == "list" or t == "ol":
            print(f"{k} {t}: " + " ‖ ".join(b["items"]))
        elif t == "box":
            print(f"{k} box {b.get('kind')} | {b.get('title', '')}: {json.dumps(b['blocks'], ensure_ascii=False)}")
        elif t == "table":
            print(f"{k} table: {json.dumps(b['rows'], ensure_ascii=False)}")
        else:
            print(f"{k} {t}: {b.get('text', '')}")


def walk_strings(v, fn):
    if isinstance(v, dict):
        return {k: (walk_strings(x, fn) if k not in ("t", "kind", "area", "crop") else x) for k, x in v.items()}
    if isinstance(v, list):
        return [walk_strings(x, fn) for x in v]
    if isinstance(v, str):
        return fn(v)
    return v


def fix(page, ops):
    old = page["blocks"]
    n = len(old)
    before = {k: [] for k in range(1, n + 2)}
    repl, delete, joins, boxes, subs = {}, set(), set(), [], []
    splits, lists = {}, []
    edited = {k: dict(b) for k, b in enumerate(old, 1)}

    def num(s):
        k = int(s)
        if not 1 <= k <= n:
            fail(f"no block {k} (page has {n})")
        return k

    for raw in ops:
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        op, _, rest = line.partition(" ")
        if op == "ok":
            continue
        if op == "s":
            a, sep, b = rest.partition(" => ")
            if not sep:
                fail(f"bad replace: {line}")
            subs.append((a, b))
        elif op == "d":
            for x in rest.split(","):
                a, _, b = x.partition("-")
                delete.update(range(num(a), num(b or a) + 1))
        elif op == "sp":
            k, _, mark = rest.partition(" ")
            b = edited[num(k)]
            i = b.get("text", "").find(mark)
            if i < 0:
                fail(f"split {k}: {mark!r} not found")
            i += len(mark)
            splits.setdefault(int(k), []).append(i)
        elif op in ("l", "o"):
            a, _, b = rest.partition("-")
            lists.append((num(a), num(b or a), "list" if op == "l" else "ol"))
        elif op in ("b", "i"):
            k, _, js = rest.partition(" ")
            k = int(k) if op == "i" and int(k) == n + 1 else num(k)
            (repl.__setitem__(k, parse_blocks(js)) if op == "b" else before[k].extend(parse_blocks(js)))
        elif op == "a":
            before[n + 1].extend(parse_blocks(rest))
        elif op == "j":
            k = num(rest)
            num(k + 1)
            joins.add(k)
        elif op == "t":
            k, _, t = rest.partition(" ")
            edited[num(k)]["t"] = t.strip()
        elif op in ("c", "f", "F", "w"):
            k, _, v = rest.partition(" ")
            b = edited[num(k)]
            if b["t"] != "fig":
                fail(f"block {k} is not a figure")
            if op == "c":
                b["caption"] = v.strip()
            elif op == "w":
                b["w"] = float(v)
            else:
                box = [int(x) for x in v.split()]
                b.pop("area", None)
                b.pop("crop", None)
                b["area" if op == "f" else "crop"] = box
        elif op == "x":
            span, _, title = rest.partition(" ")
            kind, _, title = title.partition("|")
            a, _, b = span.partition("-")
            boxes.append((num(a), num(b or a), kind.strip(), title.strip()))
        else:
            fail(f"unknown edit: {line}")
    for k in sorted(joins, reverse=True):
        a, b = edited[k], edited[k + 1]
        if "text" not in a or "text" not in b:
            fail(f"join {k}: both blocks need text")
        a["text"] = a["text"].rstrip() + " " + b["text"].lstrip()
        delete.add(k + 1)
    pieces = {}
    for k, cuts in splits.items():
        text, prev, parts = edited[k]["text"], 0, []
        for i in sorted(cuts) + [None]:
            parts.append(text[prev:i].strip())
            prev = i
        pieces[k] = parts
    for a, b, t in lists:
        items = []
        for j in range(a, b + 1):
            if "items" in edited[j]:
                items += edited[j]["items"]
            else:
                items += pieces.get(j, [edited[j].get("text", "")])
        repl[a] = [{"t": t, "items": [x for x in items if x]}]
        delete.update(range(a + 1, b + 1))
    for k, parts in pieces.items():
        if k not in repl:
            repl[k] = [dict(edited[k], text=p) for p in parts if p]
    out_of = {}  # original block -> list of resulting blocks
    for k in range(1, n + 1):
        res = list(before[k])
        if k not in delete:
            res += repl.get(k, [edited[k]])
        out_of[k] = res
    result = []
    k = 1
    while k <= n:
        box = next((bx for bx in boxes if bx[0] == k), None)
        if box:
            a, b, kind, title = box
            inner = [x for j in range(a, b + 1) for x in out_of[j]]
            blk = {"t": "box", "kind": kind, "title": title, "blocks": inner}
            if not title:
                del blk["title"]
            result.append(blk)
            k = b + 1
        else:
            result += out_of[k]
            k += 1
    result += before[n + 1]
    used = [0] * len(subs)

    def sub(s):
        for i, (a, b) in enumerate(subs):
            if a in s:
                used[i] += 1
                s = s.replace(a, b)
        return s

    result = walk_strings(result, sub)
    for i, c in enumerate(used):
        if not c:
            fail(f"replace not found: {subs[i][0]!r}")
    page = dict(page)
    page.pop("draft", None)
    page["blocks"] = result
    return page


def main():
    work, cmd, n = sys.argv[1], sys.argv[2], int(sys.argv[3])
    path = os.path.join(work, "src", f"p{n:03d}.json")
    page = json.load(open(path, encoding="utf-8-sig"))
    if cmd == "show":
        print(f"p{n:03d} ch{page.get('chapter')}" + (" DRAFT" if page.get("draft") else " done"))
        show(page)
        return
    if cmd != "fix":
        fail("command is show or fix")
    sys.stdin.reconfigure(encoding="utf-8")
    new = fix(page, sys.stdin.read().splitlines())
    text = dump(new)
    json.loads(text)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)
    print(f"p{n:03d}: {len(new['blocks'])} blocks")
    show(new)


if __name__ == "__main__":
    main()
