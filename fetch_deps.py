import os
import sys
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
import shutil
import glob

REPOS = [
    "https://dl.google.com/dl/android/maven2",
    "https://repo1.maven.org/maven2",
    "https://api.xposed.info",
]

GRADLE_CACHE = "/data/user/0/com.agy/files/.gradle/caches/modules-2/files-2.1"
DEPS_DIR = os.path.abspath("deps")
os.makedirs(DEPS_DIR, exist_ok=True)

visited = {}  # (g, a) -> version

def fetch_file(g, a, v, ext):
    rel = f"{g.replace('.', '/')}/{a}/{v}/{a}-{v}.{ext}"
    local_path = os.path.join(DEPS_DIR, f"{g}__{a}__{v}.{ext}")
    if os.path.exists(local_path):
        return local_path

    # Check Gradle cache first
    cache_pattern = os.path.join(GRADLE_CACHE, g, a, v, "*", f"{a}-{v}.{ext}")
    matches = glob.glob(cache_pattern)
    if matches:
        shutil.copyfile(matches[0], local_path)
        return local_path

    for repo in REPOS:
        url = f"{repo}/{rel}"
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
            with urllib.request.urlopen(req, timeout=20) as resp:
                if resp.status == 200:
                    with open(local_path, "wb") as f:
                        f.write(resp.read())
                    return local_path
        except Exception:
            continue
    return None

def parse_pom(pom_path):
    tree = ET.parse(pom_path)
    root = tree.getroot()
    ns = ""
    if root.tag.startswith("{"):
        ns = root.tag.split("}")[0] + "}"

    props = {}
    props_el = root.find(f"{ns}properties")
    if props_el is not None:
        for p in props_el:
            tag = p.tag.replace(ns, "")
            props[tag] = (p.text or "").strip()

    packaging = "jar"
    pkg_el = root.find(f"{ns}packaging")
    if pkg_el is not None and pkg_el.text:
        packaging = pkg_el.text.strip()

    deps = []
    deps_el = root.find(f"{ns}dependencies")
    if deps_el is not None:
        for d in deps_el.findall(f"{ns}dependency"):
            g = d.findtext(f"{ns}groupId", "").strip()
            a = d.findtext(f"{ns}artifactId", "").strip()
            v = d.findtext(f"{ns}version", "").strip()
            scope = d.findtext(f"{ns}scope", "compile").strip()
            opt = d.findtext(f"{ns}optional", "false").strip()
            if opt == "true" or scope not in ("compile", "runtime"):
                continue
            if v.startswith("${") and v.endswith("}"):
                v = props.get(v[2:-1], v)
            # Clean version ranges like [1.2.3]
            if v.startswith("[") and v.endswith("]"):
                v = v[1:-1].split(",")[0].strip()
            if g and a and v:
                deps.append((g, a, v))
    return packaging, deps

def resolve(g, a, v, depth=0):
    if (g, a) in visited:
        return
    visited[(g, a)] = v
    pom = fetch_file(g, a, v, "pom")
    if not pom:
        print(f"{'  '*depth}! Missing POM: {g}:{a}:{v}")
        return
    packaging, deps = parse_pom(pom)
    art = fetch_file(g, a, v, "aar" if packaging == "aar" else "jar")
    if not art and packaging == "aar":
        art = fetch_file(g, a, v, "jar")
    print(f"{'  '*depth}+ {g}:{a}:{v} ({os.path.basename(art) if art else 'NONE'})")
    for dg, da, dv in deps:
        resolve(dg, da, dv, depth + 1)

print("Resolving Xposed API (compileOnly)...")
xposed_pom = fetch_file("de.robv.android.xposed", "api", "82", "pom")
xposed_jar = fetch_file("de.robv.android.xposed", "api", "82", "jar")
print("Xposed jar:", xposed_jar)

print("\nResolving ML Kit Translate...")
resolve("com.google.mlkit", "translate", "17.0.3")
print("\nDone! Total artifacts:", len(visited))
