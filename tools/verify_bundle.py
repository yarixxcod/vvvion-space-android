#!/usr/bin/env python3
"""Compare the bundled site files (android/app/src/main/assets/www) with what https://vvvion.space serves RIGHT NOW, byte for byte.
Exit code 1 if a content-hashed file differs/is gone (the bundle is stale: re-run tools/bundle_live.py), 0 otherwise.
Non-hashed files (sounds, persona art, icons) may legitimately change on the site: reported, not fatal (the app revalidates them).
usage: verify_bundle.py [WWW_DIR]"""
import hashlib, json, os, sys, urllib.request, urllib.error, concurrent.futures as cf
BASE = "https://vvvion.space"
UA = {"User-Agent": "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"}
www = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "android", "app", "src", "main", "assets", "www"))
man = json.load(open(os.path.join(www, "manifest.json")))
def fetch(e):
    url = e["url"] if e["url"].startswith("http") else BASE + e["url"]
    try:
        d = urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60).read()
    except urllib.error.HTTPError as ex: return e, "HTTP %d" % ex.code
    except Exception as ex: return e, "ERR %s" % ex
    local = open(os.path.join(www, "..", e["file"]), "rb").read()
    return e, ("same" if d == local else "DIFF")
items = man["files"] + man["external"]
with cf.ThreadPoolExecutor(8) as ex: res = list(ex.map(fetch, items))
cnt = {}; bad = []
for e, r in res:
    k = (e["kind"], "same" if r == "same" else "other"); cnt[k] = cnt.get(k, 0) + 1
    if r != "same": bad.append((e["kind"], e["url"], r))
print("manifest generated:", man["generated"])
for kind in ("hashed", "static", "ext"):
    print(f"{kind:7s} total {sum(v for (kk,_),v in cnt.items() if kk==kind):3d}  identical to live: {cnt.get((kind,'same'),0):3d}  different/missing: {cnt.get((kind,'other'),0):3d}")
for b in bad: print("  ", *b)
sys.exit(1 if any(k == "hashed" for k, _, _ in bad) else 0)
