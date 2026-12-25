import os
import shutil
import subprocess
import zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
SDK = r"C:\Users\yusuf\.gemini\antigravity\scratch\android-sdk"
BUILD_TOOLS = os.path.join(SDK, "android-15")
ANDROID_JAR = os.path.join(SDK, "android-35", "android.jar")
JDK = r"C:\Program Files\Microsoft\jdk-17.0.21.103-hotspot"
JDK_BIN = os.path.join(JDK, "bin")

AAPT2 = os.path.join(BUILD_TOOLS, "aapt2.exe")
D8 = os.path.join(BUILD_TOOLS, "d8.bat")
ZIPALIGN = os.path.join(BUILD_TOOLS, "zipalign.exe")
APKSIGNER = os.path.join(BUILD_TOOLS, "apksigner.bat")
JAVAC = os.path.join(JDK_BIN, "javac.exe")
KEYTOOL = os.path.join(JDK_BIN, "keytool.exe")

ENV = os.environ.copy()
ENV["JAVA_HOME"] = JDK
ENV["PATH"] = JDK_BIN + os.pathsep + ENV.get("PATH", "")

BUILD = os.path.join(ROOT, "build")
GEN = os.path.join(BUILD, "gen")
OBJ = os.path.join(BUILD, "obj")
DEX = os.path.join(BUILD, "dex")
RES_OUT = os.path.join(BUILD, "res.zip")
KEYSTORE = os.path.join(ROOT, "hud.keystore")

if os.path.exists(BUILD):
    shutil.rmtree(BUILD)
for d in (GEN, OBJ, DEX):
    os.makedirs(d, exist_ok=True)


def run(cmd):
    subprocess.run(cmd, check=True, env=ENV)


run([AAPT2, "compile", "--dir", os.path.join(ROOT, "res"), "-o", RES_OUT])

unsigned_apk = os.path.join(BUILD, "app-unaligned.apk")
run([
    AAPT2, "link", "-I", ANDROID_JAR,
    "--manifest", os.path.join(ROOT, "AndroidManifest.xml"),
    "--java", GEN, "-o", unsigned_apk, RES_OUT,
])

java_files = []
for base in (os.path.join(ROOT, "src"), GEN):
    for dp, _, fns in os.walk(base):
        for fn in fns:
            if fn.endswith(".java"):
                java_files.append(os.path.join(dp, fn))

run([JAVAC, "-source", "11", "-target", "11", "-encoding", "UTF-8", "-classpath", ANDROID_JAR, "-d", OBJ] + java_files)

class_files = []
for dp, _, fns in os.walk(OBJ):
    for fn in fns:
        if fn.endswith(".class"):
            class_files.append(os.path.join(dp, fn))

run([D8, "--min-api", "31", "--lib", ANDROID_JAR, "--output", DEX] + class_files)

with zipfile.ZipFile(unsigned_apk, "a", compression=zipfile.ZIP_DEFLATED) as zf:
    zf.write(os.path.join(DEX, "classes.dex"), "classes.dex")

aligned_apk = os.path.join(BUILD, "app-aligned.apk")
run([ZIPALIGN, "-f", "-p", "4", unsigned_apk, aligned_apk])

KS_PASS = os.environ.get("KEYSTORE_PASSWORD", "changeit")
KEY_PASS = os.environ.get("KEY_PASSWORD", KS_PASS)
if not os.path.exists(KEYSTORE):
    run([
        KEYTOOL, "-genkeypair", "-v", "-keystore", KEYSTORE,
        "-storepass", KS_PASS, "-alias", "kilithud", "-keypass", KEY_PASS,
        "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
        "-dname", "CN=KilitHUD, O=Yusuf, C=TR",
    ])

final_apk = os.path.join(ROOT, "kilit-hud.apk")
run([
    APKSIGNER, "sign", "--ks", KEYSTORE, "--ks-pass", f"pass:{KS_PASS}",
    "--key-pass", f"pass:{KEY_PASS}", "--ks-key-alias", "kilithud",
    "--out", final_apk, aligned_apk,
])

print("SUCCESS! Built:", final_apk, f"({os.path.getsize(final_apk)} bytes)")
