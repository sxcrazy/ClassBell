"""使用本地 JDK 17 和 Android 35 工具编译、签名并验证课铃。"""
from pathlib import Path
import os
import json
import secrets
import shutil
import subprocess
import tempfile
from zipfile import ZipFile, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parent
APP = ROOT / "app"
TOOLS = ROOT / ".tools"
SDK = Path(os.environ.get("ANDROID_HOME", TOOLS))
BT = SDK / "build-tools" / "35.0.0"
PLATFORM = SDK / "platforms" / "android-35" / "android.jar"
if not BT.exists():
    BT = TOOLS / "android-15"
if not PLATFORM.exists():
    PLATFORM = TOOLS / "android-35" / "android.jar"
BUILD = ROOT / ".build"
BUILD.mkdir(exist_ok=True)
TOOLS.mkdir(exist_ok=True)
JDK = Path(os.environ["JAVA_HOME"]) / "bin" if "JAVA_HOME" in os.environ else None

def jdk(tool):
    return str(JDK / tool) if JDK else tool

def sdk_path(arg):
    # Windows 的 aapt2 可能无法识别含中文的绝对路径，包括旁边目录的 SDK。
    if isinstance(arg, Path) and arg.is_absolute():
        try:
            return os.path.relpath(arg, ROOT)
        except ValueError:  # 不同盘符之间只能使用绝对路径
            pass
    return str(arg)

def run(*args):
    command = [str(args[0])]
    for a in args[1:]:
        command.append(sdk_path(a))
    subprocess.run(command, check=True, cwd=ROOT)

def keystore():
    path = TOOLS / "bell.p12"
    secret = TOOLS / "bell.keypass"
    if not path.exists() and not secret.exists():
        with secret.open("x",encoding="ascii") as f:
            f.write(secrets.token_urlsafe(32))
        run(jdk("keytool"),"-genkeypair","-storetype","PKCS12","-keystore",path,
            "-storepass:file",secret,"-alias","bell","-keyalg","RSA","-keysize","3072",
            "-validity","10000","-dname","CN=Class Bell Local")
    if not (path.exists() and secret.exists()):
        raise ValueError("课铃签名文件不完整，请恢复 .tools 中的签名文件。")
    return path, secret

def build(out):
    gen = out / "gen"
    classes = out / "classes"
    assets = out / "assets"
    for directory in (gen, classes, assets):
        directory.mkdir()
    defaults = (APP / "defaults.json").read_bytes()
    if json.loads(defaults)["courses"] != []:
        raise ValueError("通用安装包的初始课表必须为空")
    (assets / "courses.json").write_bytes(defaults)
    resources = out / "resources.zip"
    raw = out / "unsigned.apk"
    aligned = out / "aligned.apk"
    final = out / "bell.apk"
    aapt = BT / ("aapt2.exe" if os.name=="nt" else "aapt2")
    run(aapt,"compile","--dir",APP / "res","-o",resources)
    run(aapt,"link","-I",PLATFORM,"--manifest",APP / "AndroidManifest.xml",
        "--java",gen,"-A",assets,"-o",raw,resources)
    source = sorted((APP / "src").rglob("*.java")) + sorted(gen.rglob("*.java"))
    boot = os.pathsep.join(sdk_path(p)
                           for p in [BT / "core-lambda-stubs.jar", PLATFORM])
    run(jdk("javac"),"-encoding","UTF-8","-source","8","-target","8",
        "-bootclasspath",boot,"-d",classes,*source)
    jar = out / "app.jar"
    run(jdk("jar"),"cf",jar,"-C",classes,".")
    run(jdk("java"),"-cp",BT / "lib/d8.jar","com.android.tools.r8.D8",
        "--release","--lib",PLATFORM,"--min-api","26","--output",out,jar)
    with ZipFile(raw,"a",ZIP_DEFLATED) as apk:
        apk.write(out / "classes.dex","classes.dex")
    run(BT / ("zipalign.exe" if os.name=="nt" else "zipalign"),"-f","4",raw,aligned)
    path,secret = keystore()
    signer = (jdk("java"),"-jar",BT / "lib/apksigner.jar")
    run(*signer,"sign","--ks",path,"--ks-pass","file:"+str(secret.relative_to(ROOT)),"--ks-key-alias","bell",
        "--v4-signing-enabled","false","--out",final,aligned)
    run(*signer,"verify","--verbose","--print-certs",final)
    run(BT / ("zipalign.exe" if os.name=="nt" else "zipalign"),"-c","4",final)
    with ZipFile(final) as apk:
        assert apk.testzip() is None
        assert apk.read("assets/courses.json") == defaults
        assert [p for p in apk.namelist() if p.startswith("assets/")] == ["assets/courses.json"]
        assert apk.read("classes.dex").startswith(b"dex\n")
    shutil.copyfile(final,ROOT / "课铃.apk")
    name = "课铃-2.3.1-通用版.apk"
    shutil.copyfile(final,ROOT / name)
    with ZipFile(ROOT / "课铃手机安装包.zip","w",ZIP_DEFLATED) as package:
        package.write(final, name)
        package.writestr("使用说明.txt",(ROOT / "使用说明.md").read_text(encoding="utf-8").encode("utf-8-sig"))
    print("已生成课铃 2.3.1 通用安装包")

if __name__ == "__main__":
    with tempfile.TemporaryDirectory(dir=BUILD) as folder:
        build(Path(folder))
