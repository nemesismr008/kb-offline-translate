import os
import glob
import zipfile
import shutil
import subprocess
import xml.etree.ElementTree as ET

ANDROID_JAR = "/data/user/0/com.agy/files/android-sdk/platforms/android-35/android.jar"
DEPS_DIR = os.path.abspath("deps")
BUILD_DIR = os.path.abspath("build_native")
EXPLODED_DIR = os.path.join(BUILD_DIR, "exploded")
RES_FLAT_DIR = os.path.join(BUILD_DIR, "res_flat")
GEN_SRC_DIR = os.path.join(BUILD_DIR, "gen_src")
CLASSES_DIR = os.path.join(BUILD_DIR, "classes")
DEX_DIR = os.path.join(BUILD_DIR, "dex")

shutil.rmtree(BUILD_DIR, ignore_errors=True)
for d in [EXPLODED_DIR, RES_FLAT_DIR, GEN_SRC_DIR, CLASSES_DIR, DEX_DIR]:
    os.makedirs(d, exist_ok=True)

def run(cmd):
    print("+", " ".join(cmd) if isinstance(cmd, list) else cmd)
    subprocess.check_call(cmd)

runtime_jars = []
compile_only_jars = []
aar_res_dirs = []
jni_arm64_files = []
manifest_app_nodes = []

ANDROID_NS = "http://schemas.android.com/apk/res/android"
ET.register_namespace("android", ANDROID_NS)

# 1. Extract AARs and collect JARs
for path in sorted(glob.glob(os.path.join(DEPS_DIR, "*"))):
    name = os.path.basename(path)
    if name.endswith(".pom"):
        continue
    if "de.robv.android.xposed__api" in name:
        compile_only_jars.append(path)
        continue
    if name.endswith(".jar"):
        runtime_jars.append(path)
    elif name.endswith(".aar"):
        out = os.path.join(EXPLODED_DIR, name[:-4])
        with zipfile.ZipFile(path, "r") as z:
            z.extractall(out)
        cj = os.path.join(out, "classes.jar")
        if os.path.exists(cj):
            runtime_jars.append(cj)
        for lj in glob.glob(os.path.join(out, "libs", "*.jar")):
            runtime_jars.append(lj)
        rdir = os.path.join(out, "res")
        if os.path.isdir(rdir) and os.listdir(rdir):
            aar_res_dirs.append((name, rdir))
        for so in glob.glob(os.path.join(out, "jni", "arm64-v8a", "*.so")):
            jni_arm64_files.append(so)
        mf = os.path.join(out, "AndroidManifest.xml")
        if os.path.exists(mf):
            try:
                tree = ET.parse(mf)
                root = tree.getroot()
                pkg = root.attrib.get("package", "")
                app_el = root.find("application")
                if app_el is not None:
                    for child in list(app_el):
                        # Replace ${applicationId}
                        xml_str = ET.tostring(child, encoding="unicode")
                        xml_str = xml_str.replace("${applicationId}", "io.github.nemesismr008.kbtranslate")
                        manifest_app_nodes.append((pkg, ET.fromstring(xml_str)))
            except Exception as e:
                print("Manifest parse warn:", name, e)

# 2. Merge AAR manifest components into build_native/AndroidManifest.xml
base_tree = ET.parse("app/src/main/AndroidManifest.xml")
base_root = base_tree.getroot()
base_app = base_root.find("application")
seen_nodes = {}
for child in list(base_app):
    n = child.attrib.get(f"{{{ANDROID_NS}}}name")
    if n:
        seen_nodes[(child.tag, n)] = child

extra_packages = []
for pkg, node in manifest_app_nodes:
    if pkg and pkg not in extra_packages and pkg != "io.github.nemesismr008.kbtranslate":
        extra_packages.append(pkg)
    if node.tag in ("provider", "service", "activity", "receiver", "meta-data"):
        n = node.attrib.get(f"{{{ANDROID_NS}}}name", "")
        if n.startswith(".") and pkg:
            n = pkg + n
            node.attrib[f"{{{ANDROID_NS}}}name"] = n
        for sub in list(node):
            sub_name = sub.attrib.get(f"{{{ANDROID_NS}}}name", "")
            if "EmojiCompatInitializer" in sub_name:
                node.remove(sub)
        key = (node.tag, n)
        if key not in seen_nodes:
            seen_nodes[key] = node
            base_app.append(node)
        else:
            existing = seen_nodes[key]
            for sub in list(node):
                existing.append(sub)

base_root.attrib["package"] = "io.github.nemesismr008.kbtranslate"
base_root.attrib[f"{{{ANDROID_NS}}}versionCode"] = "2"
base_root.attrib[f"{{{ANDROID_NS}}}versionName"] = "1.1"

merged_manifest = os.path.join(BUILD_DIR, "AndroidManifest.xml")
base_tree.write(merged_manifest, encoding="utf-8", xml_declaration=True)
print("Merged manifest written:", merged_manifest)

# 3. Compile resources with aapt2
flat_zips = []
for idx, (name, rdir) in enumerate(aar_res_dirs):
    out_zip = os.path.join(RES_FLAT_DIR, f"aar_{idx}.zip")
    run(["aapt2", "compile", "--dir", rdir, "-o", out_zip])
    flat_zips.append(out_zip)

app_res_zip = os.path.join(RES_FLAT_DIR, "app_res.zip")
run(["aapt2", "compile", "--dir", "app/src/main/res", "-o", app_res_zip])
flat_zips.append(app_res_zip)

unaligned_apk = os.path.join(BUILD_DIR, "unaligned.apk")
link_cmd = [
    "aapt2", "link",
    "-I", ANDROID_JAR,
    "--manifest", merged_manifest,
    "--java", GEN_SRC_DIR,
    "--auto-add-overlay",
    "--min-sdk-version", "26",
    "--target-sdk-version", "35",
    "-A", "app/src/main/assets",
    "-o", unaligned_apk,
]
if extra_packages:
    link_cmd.extend(["--extra-packages", ":".join(extra_packages)])
for fz in flat_zips:
    link_cmd.extend(["-R", fz])
run(link_cmd)

# 4. Compile Java sources
java_files = glob.glob("app/src/main/java/io/github/nemesismr008/kbtranslate/*.java")
for rjava in glob.glob(os.path.join(GEN_SRC_DIR, "**", "*.java"), recursive=True):
    java_files.append(rjava)

cp = ANDROID_JAR + ":" + ":".join(compile_only_jars + runtime_jars)
run([
    "javac",
    "--release", "17",
    "-cp", cp,
    "-d", CLASSES_DIR,
] + java_files)

# 5. Dex with d8
class_files = glob.glob(os.path.join(CLASSES_DIR, "**", "*.class"), recursive=True)
d8_cmd = [
    "d8",
    "--release",
    "--min-api", "26",
    "--lib", ANDROID_JAR,
    "--output", DEX_DIR,
] + class_files + runtime_jars
run(d8_cmd)

# 6. Package dex + native libs into APK
final_unsigned = os.path.join(BUILD_DIR, "unsigned.apk")
shutil.copyfile(unaligned_apk, final_unsigned)

with zipfile.ZipFile(final_unsigned, "a") as z:
    for dex in sorted(glob.glob(os.path.join(DEX_DIR, "classes*.dex"))):
        z.write(dex, os.path.basename(dex), compress_type=zipfile.ZIP_DEFLATED)
    for so in jni_arm64_files:
        # Store .so uncompressed for Android 6+ direct extraction-free loading
        arcname = "lib/arm64-v8a/" + os.path.basename(so)
        if arcname not in z.namelist():
            z.write(so, arcname, compress_type=zipfile.ZIP_STORED)

# 7. Sign APK
ks = os.path.join(BUILD_DIR, "debug.keystore")
run([
    "keytool", "-genkeypair", "-v",
    "-keystore", ks,
    "-storepass", "android",
    "-alias", "androiddebugkey",
    "-keypass", "android",
    "-keyalg", "RSA",
    "-keysize", "2048",
    "-validity", "10000",
    "-dname", "CN=Android Debug,O=Android,C=US",
])

signed_apk = os.path.abspath("kb-offline-translate.apk")
run([
    "apksigner", "sign",
    "--ks", ks,
    "--ks-pass", "pass:android",
    "--key-pass", "pass:android",
    "--out", signed_apk,
    final_unsigned,
])

print("\nSUCCESS! Built and signed:", signed_apk)
