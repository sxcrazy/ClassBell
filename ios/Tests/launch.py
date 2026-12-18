"""Launch a clean simulator install. The debug-only marker is written from Home.task."""
import json
import subprocess
import sys
import time
from pathlib import Path


def sim(*args, timeout=45):
    print("simctl", *args, flush=True)
    return subprocess.check_output(["xcrun", "simctl", *args], timeout=timeout, text=True).strip()


bundle = "cn.xiaomeng.bell.ios"
devices = json.loads(sim("list", "devices", "available", "-j"))["devices"]
sdk = subprocess.check_output(["xcrun", "--sdk", "iphonesimulator", "--show-sdk-version"], text=True)
major = int(sdk.split(".")[0])
candidates = []
for runtime, phones in devices.items():
    if ".iOS-" not in runtime:
        continue
    version = tuple(map(int, runtime.split(".iOS-")[1].split("-")))
    if 17 <= version[0] <= major:
        for phone in phones:
            if "iPhone" in phone["name"] and phone["state"] == "Shutdown":
                candidates.append((version, phone["udid"]))
if not candidates:
    sys.exit("No idle compatible iPhone simulator. Install an iOS runtime in Xcode.")
device = max(candidates)[1]
try:
    sim("bootstatus", device, "-b", timeout=180)
    sim("install", device, sys.argv[1])
    directory = Path(sim("get_app_container", device, bundle, "data"))
    marker = directory / "Documents" / "ready"
    marker.unlink(missing_ok=True)
    sim("launch", device, bundle, "-smoke")
    for _ in range(45):
        if marker.exists() and marker.read_bytes() == b"ClassBell":
            print("PASS iOS simulator rendered Home")
            break
        time.sleep(1)
    else:
        sys.exit("App did not reach Home")
finally:
    sim("shutdown", device, timeout=30)
