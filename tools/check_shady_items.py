#!/usr/bin/env python3
"""Checks shady_items.txt against shady_deals.txt: every deal has a full chain on both sides, nothing is stray."""
import re, sys, collections
d = "src/main/resources/assets/pronemod/dialogue/"
keys, seen = [], set()
for l in open(d + "shady_deals.txt", encoding="utf-8"):
    if not l.startswith("deal"): continue
    p = [x.strip() for x in l.split("|")]
    flags = dict(f.split("=", 1) for f in p[4].split(";") if "=" in f)
    base = flags.get("name") or p[2].split()[0].split(":")[1]
    slug = re.sub(r"[^a-z0-9]+", "-", base.lower()).strip("-")
    k, n = slug, 2
    while k in seen: k, n = f"{slug}-{n}", n + 1
    seen.add(k); keys.append(k)
chats = collections.defaultdict(lambda: {"g": [], "a": []})
errors = []
for i, l in enumerate(open(d + "shady_items.txt", encoding="utf-8"), 1):
    l = l.strip()
    if not l or l.startswith("#"): continue
    f = [x.strip() for x in l.split("|")]
    if len(f) != 4 or f[1] not in ("g", "a") or not f[2] or not f[3]:
        errors.append(f"line {i}: malformed: {l[:60]}"); continue
    chats[f[0]][f[1]].append((f[2], f[3]))
for k in keys:
    for side in "ga":
        n = len(chats[k][side]) if k in chats else 0
        if n != 3: errors.append(f"{k}: {n} {side}-pairs (want 3)")
for k in chats:
    if k not in keys: errors.append(f"unknown deal key: {k}")
allp = [p for k in chats for s in "ga" for p in chats[k][s]]
for c, n in collections.Counter(p[0] for p in allp).items():
    if n > 1: errors.append(f"player line used {n}x: {c[:60]}")
for c, n in collections.Counter(p[1] for p in allp).items():
    if n > 1: errors.append(f"answer used {n}x: {c[:60]}")
for k in chats:
    for s in "ga":
        for a, b in chats[k][s]:
            if len(a) > 120 or len(b) > 140: errors.append(f"{k}/{s}: long line: {a[:40]}")
print(f"{len(keys)} deals, {len(allp)} pairs ({len(allp)*2} lines)")
print("\n".join(errors) if errors else "OK")
sys.exit(1 if errors else 0)
