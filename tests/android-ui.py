"""Confirm that an Android launch with no USB storage always leaves usable controls."""
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from pathlib import Path


def adb(*args):
    return subprocess.check_output(["adb", *args], timeout=30)


def capture(name, label):
    for attempt in range(8):
        time.sleep(1)
        adb("shell", "uiautomator", "dump", "/sdcard/window.xml")
        root = ET.fromstring(adb("exec-out", "cat", "/sdcard/window.xml"))
        node = next((x for x in root.iter("node") if x.get("text") == label), None)
        if node is not None:
            break
    Path("screenshots", name + ".png").write_bytes(adb("exec-out", "screencap", "-p"))
    if node is None:
        raise AssertionError((label, [x.get("text") for x in root.iter("node")]))
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
    assert x2 > x1 and y2 > y1
    print("PASS", name, label, node.get("bounds"))
    return str((x1+x2)//2), str((y1+y2)//2)


usb = capture("home", "Otwórz dysk USB")
adb("shell", "input", "tap", *usb)
back = capture("usb", "Wstecz")
adb("shell", "input", "tap", *back)
capture("return", "Diagnostyka USB")
adb("shell", "settings", "put", "system", "font_scale", "1.35")
time.sleep(2)
capture("large", "Otwórz dysk USB")
