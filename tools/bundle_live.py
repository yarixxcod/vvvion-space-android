#!/usr/bin/env python3
"""Fill android/app/src/main/assets/www with the site's static files that are CURRENTLY served by https://vvvion.space.

The live site is the source of truth: every file is downloaded over HTTP from production, kept only on HTTP 200 and with a
static MIME type, and written together with its SHA-256 into www/manifest.json. Nothing is taken from a local build of the
web repository (that build is only a cross-check, see --compare-build), because production is not guaranteed to be built from
the same commit.

What goes in:  /assets/<name>-<hash>.{js,css,woff2,svg,png,webp,jpg} (content-hashed Vite output),
               /sounds/*.mp3, /personas/*.svg, icons/favicons (non-hashed: served from the APK and revalidated in the background),
               Google Fonts CSS + the cyrillic/cyrillic-ext/latin/latin-ext woff2 files the site's <link> asks for.
What never goes in: HTML, /api, manifest/sw.js, .woff/.ttf (WebView uses woff2), wasm/.data, pglite/initdb (server-only database engine),
               anything personalised.

usage: bundle_live.py [--out DIR] [--compare-build PATH_TO_LOCAL_STATIC] [--dry]
"""
import argparse, datetime, hashlib, json, os, re, shutil, sys, urllib.request, urllib.error

ORIGIN = "https://vvvion.space"
# CI builds the exact site release that goes to the server and reads it locally; by default the live site is read.
BASE = os.environ.get("VV_BUNDLE_BASE", ORIGIN)
UA = {"User-Agent": "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36"}
SEED_PAGES = ["/", "/login", "/about", "/updates", "/c/messages", "/c/feed", "/c/play", "/c/services", "/c/disk", "/c/bank", "/c/shop", "/disk"]
HASHED_EXT = ("js", "css", "woff2", "svg", "png", "webp", "jpg")
SKIP = re.compile(r"^(pglite|initdb)[-.]|\.(woff|ttf|wasm|data)$", re.I)
GF_SUBSETS = ("cyrillic", "cyrillic-ext", "latin", "latin-ext")
GF_HOSTS = ("https://fonts.googleapis.com/", "https://fonts.gstatic.com/")
MIME = {"js": "text/javascript", "css": "text/css", "woff2": "font/woff2", "svg": "image/svg+xml", "png": "image/png", "webp": "image/webp",
        "jpg": "image/jpeg", "mp3": "audio/mpeg", "ico": "image/x-icon"}
STATIC_KNOWN = ["/favicon.ico", "/favicon.svg", "/icon-192.png", "/icon-512.png", "/icon-maskable-512.png"]

def get(url, ua=UA):
    try:
        r = urllib.request.urlopen(urllib.request.Request(url, headers=ua), timeout=60)
        return r.status, r.read(), r.headers
    except urllib.error.HTTPError as e:
        return e.code, b"", e.headers
    except Exception as e:
        return 0, b"", {}

def ext(p): return p.rsplit(".", 1)[-1].lower() if "." in p.rsplit("/", 1)[-1] else ""
def sha(b): return hashlib.sha256(b).hexdigest()

def main():
    ap = argparse.ArgumentParser(); ap.add_argument("--out", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "android", "app", "src", "main", "assets", "www"))
    ap.add_argument("--compare-build"); ap.add_argument("--dry", action="store_true"); a = ap.parse_args()
    out = os.path.abspath(a.out)

    # 1) crawl the import graph of the live site
    todo, seen, files, rejected = set(), set(), {}, []
    gf_url = None
    for pg in SEED_PAGES:
        st, body, _ = get(BASE + pg)
        if st != 200: print(f"seed {pg}: HTTP {st}"); continue
        t = body.decode("utf-8", "replace")
        n0 = len(todo)
        todo |= set(re.findall(r'/assets/[A-Za-z0-9_.\-]+\.[A-Za-z0-9]+', t))
        for m in re.findall(r'href="(https://fonts\.googleapis\.com/css2[^"]+)"', t): gf_url = m.replace("&amp;", "&")
        print(f"seed {pg}: ok, {len(todo)-n0} new candidates")
    cand = re.compile(r'''["'`(](?:\./|/assets/|assets/)?([A-Za-z0-9_.\-]+-[A-Za-z0-9_\-]{6,12}\.(?:%s))''' % "|".join(HASHED_EXT))
    while todo:
        p = todo.pop()
        if p in seen: continue
        seen.add(p)
        name = p.rsplit("/", 1)[-1]
        if SKIP.search(name) or ext(p) not in HASHED_EXT: continue
        st, d, h = get(BASE + p)
        if st != 200 or not d: rejected.append((p, st)); continue
        ct = (h.get("content-type") or "").lower()
        if ct.startswith("text/html") or "json" in ct: rejected.append((p, "html/json")); continue
        files[p] = d
        if ext(p) in ("js", "css"):
            t = d.decode("utf-8", "replace")
            for m in cand.findall(t):
                q = "/assets/" + m
                if q not in seen: todo.add(q)
            # other static things the code refers to
            for m in re.findall(r'["\'`](/(?:sounds|personas)/[A-Za-z0-9_.\-]+\.(?:mp3|svg))', t): todo.add("\0" + m)
        # non-hashed discoveries are collected below
    extra = set()
    for p in list(seen):
        if p.startswith("\0"): extra.add(p[1:])
    # 2) non-hashed static files (live, revalidated by the app in the background)
    static = {}
    for p in sorted(extra | set(STATIC_KNOWN)):
        st, d, h = get(BASE + p)
        if st == 200 and d and not (h.get("content-type") or "").lower().startswith("text/html"): static[p] = d
        else: rejected.append((p, st))
    # known folders on the site (names are not listed anywhere): the sound effects and persona art the repository ships; each is fetched from LIVE
    for p in ["/sounds/message.mp3", "/sounds/notice.mp3", "/sounds/fail.mp3"] + ["/personas/%s.svg" % n for n in
              "archivist chef coach detective editor gardener historian jungkook lawyer navigator night poet psych socrates stoic translator tutor".split()]:
        if p in static: continue
        st, d, h = get(BASE + p)
        if st == 200 and d and not (h.get("content-type") or "").lower().startswith("text/html"): static[p] = d
        else: rejected.append((p, st))

    # 3) Google Fonts (the site's own <link>): exact URL allow-list, public files, never cookies
    ext_files = []
    gcss = None
    if gf_url:
        st, gcss, _ = get(gf_url)
        if st != 200: gcss = None
    gf = {}
    if gcss:
        t = gcss.decode("utf-8")
        for sub, block in re.findall(r"/\* ([a-z\-]+) \*/\s*@font-face \{(.*?)\}", t, re.S):
            if sub not in GF_SUBSETS: continue
            u = re.search(r"url\((https://fonts\.gstatic\.com/[^)]+\.woff2)\)", block)
            if not u: continue
            st, d, _ = get(u.group(1))
            if st == 200 and d: gf[u.group(1)] = d

    # 4) optional cross-check against a local build of the web repository
    if a.compare_build:
        S = os.path.join(a.compare_build, "assets")
        loc = {"/assets/" + n: sha(open(os.path.join(S, n), "rb").read()) for n in os.listdir(S) if not SKIP.search(n)}
        both = [p for p in loc if p in files]
        print(f"[compare] local build: {len(loc)} files; live bundle: {len(files)}; same name on both: {len(both)}; same bytes: {sum(loc[p]==sha(files[p]) for p in both)}")
        print(f"[compare] local-only (not on live under that name): {sum(1 for p in loc if p not in files and get(BASE+p)[0]!=200)}")

    total = sum(map(len, files.values())) + sum(map(len, static.values())) + sum(map(len, gf.values())) + (len(gcss) if gcss else 0)
    print(f"hashed: {len(files)}, static: {len(static)}, google fonts: {len(gf)} + css {'yes' if gcss else 'NO'}, total {total//1024} KB; rejected: {rejected}")
    if a.dry: return

    # 5) write
    offline = os.path.join(out, "offline.html"); keep = open(offline, "rb").read() if os.path.isfile(offline) else None
    shutil.rmtree(out, ignore_errors=True)
    entries, exts = [], []
    def put(rel, data):
        path = os.path.join(out, rel); os.makedirs(os.path.dirname(path), exist_ok=True); open(path, "wb").write(data)
    for p, d in sorted(files.items()):
        rel = "www" + p; put(rel[4:], d)
        entries.append({"url": p, "file": rel, "size": len(d), "sha256": sha(d), "mime": MIME[ext(p)], "kind": "hashed"})
    for p, d in sorted(static.items()):
        rel = "www/static" + p; put(rel[4:], d)
        entries.append({"url": p, "file": rel, "size": len(d), "sha256": sha(d), "mime": MIME[ext(p)], "kind": "static"})
    if gcss:
        put("ext/gfonts.css", gcss)
        exts.append({"url": gf_url, "file": "www/ext/gfonts.css", "size": len(gcss), "sha256": sha(gcss), "mime": "text/css", "kind": "ext"})
    for u, d in sorted(gf.items()):
        n = sha(d)[:16] + ".woff2"; put("ext/" + n, d)
        exts.append({"url": u, "file": "www/ext/" + n, "size": len(d), "sha256": sha(d), "mime": "font/woff2", "kind": "ext"})
    man = {"schema": 1, "origin": ORIGIN, "generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
           "source": os.environ.get("VV_BUNDLE_SOURCE", "live crawl of https://vvvion.space; each file fetched over HTTP 200"), "files": entries, "external": exts}
    if keep is not None: put("offline.html", keep)
    put("manifest.json", json.dumps(man, ensure_ascii=False, indent=1).encode())
    print("written to", out)

main()
