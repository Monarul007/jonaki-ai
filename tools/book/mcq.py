"""mcq.py TITLE < lines: 'question | a | b | c | d' (or a plain line = p, '*text' = bold p, '- a ; b ; c' = list) -> one exercise box JSON."""
import json, sys
sys.stdin.reconfigure(encoding="utf-8")
out = []
for ln in sys.stdin.read().splitlines():
    ln = ln.strip()
    if not ln:
        continue
    if ln.startswith("- "):
        out.append({"t": "list", "items": [x.strip() for x in ln[2:].split(";")]})
    elif "|" in ln:
        q, a, b, c, d = [x.strip() for x in ln.split("|")]
        out.append({"t": "p", "text": q})
        out.append({"t": "table", "header": False, "rows": [["(ক) " + a, "(খ) " + b], ["(গ) " + c, "(ঘ) " + d]]})
    elif ln.startswith("*"):
        out.append({"t": "p", "text": "**" + ln[1:] + "**"})
    else:
        out.append({"t": "p", "text": ln})
print(json.dumps({"t": "box", "kind": "exercise", "title": sys.argv[1], "blocks": out}, ensure_ascii=False))
