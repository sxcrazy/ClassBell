"""Build a public-source ZIP from an explicit list. Never collect the workspace or SDK."""
from pathlib import Path
from zipfile import ZipFile, ZIP_DEFLATED
import json
import re

root = Path(__file__).resolve().parent
files = [
    ".gitignore", "README.md", "使用说明.md", "build.py", "package_source.py",
    "app/AndroidManifest.xml", "app/defaults.json",
    "app/res/drawable/ic_bell.xml", "app/res/drawable/logo.xml",
    "app/res/drawable/widget_background.xml", "app/res/drawable/widget_badge.xml",
    "app/res/layout/widget.xml", "app/res/mipmap-anydpi-v26/ic_launcher.xml",
    "app/res/values/theme.xml", "app/res/xml/widget_info.xml", "app/res/raw/chime.wav",
    "tests/run.py", "tests/SetupTests.java", "tests/AlarmTests.java",
    "tests/ReportTests.java", "tests/WebTests.java", "tests/XlsTests.java",
]
files += ["app/src/cn/xiaomeng/bell/" + name + ".java" for name in (
    "AlarmReceiver", "Alerts", "BellWidget", "BellTimes", "CalendarFile", "Editor", "ImportFlow",
    "Lesson", "MainActivity", "PhoneCheck", "Repeat", "RestoreReceiver", "Schedule",
    "SchoolReport", "SchoolWeb", "SchoolXls", "Screen", "SetupGuide", "SetupProgress")]
if json.loads((root / "app/defaults.json").read_text(encoding="utf-8"))["courses"]:
    raise ValueError("初始课表必须为空")
payload = {}
for name in files:
    path = root / name
    if not path.resolve().is_relative_to(root) or path.is_symlink():
        raise ValueError(name)
    data = path.read_bytes()
    if re.search(rb"(?:_sn|v_ids)=[A-Za-z0-9%]{12,}|BEGIN (?:RSA |EC )?PRIVATE KEY|[A-Z]:[\\/]Users[\\/]",data,re.I):
        raise ValueError("请检查个人数据 " + name)
    payload[name] = data
target = root / "ClassBell-2.3.1-source.zip"
with ZipFile(target, "w", ZIP_DEFLATED) as archive:
    for name, data in payload.items():
        archive.writestr("ClassBell/" + name, data)
with ZipFile(target) as archive:
    assert archive.testzip() is None
    print(target.name, len(archive.namelist()), "source files")
