"""Drives an Android emulator over adb: screen, taps, screenshots and a list of failures."""
import re
import subprocess
import time
from pathlib import Path
from xml.etree import ElementTree

out = Path("smoke-out")
shots = 0
failures = []


def adb(*args, check=True, timeout=120):
    done = subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)
    if check and done.returncode:
        raise RuntimeError("adb %s: %s%s" % (" ".join(args), done.stdout, done.stderr))
    return done.stdout


def shell(command, **options):
    return adb("shell", command, **options)


def shot(name):
    global shots
    shots += 1
    data = subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True, timeout=60).stdout
    (out / ("%02d-%s.png" % (shots, name))).write_bytes(data)


def nodes():
    for _ in range(4):
        shell("uiautomator dump /sdcard/ui.xml", check=False)
        raw = adb("exec-out", "cat", "/sdcard/ui.xml", check=False)
        try:
            return list(ElementTree.fromstring(raw[raw.index("<?xml"):]).iter("node"))
        except (ValueError, ElementTree.ParseError):
            time.sleep(1)
    return []


def find(text):
    for node in nodes():
        if text in (node.get("text") or "") or text in (node.get("content-desc") or ""):
            x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
            return (x1 + x2) // 2, (y1 + y2) // 2
    return None


def reach(text, scrolls=8):
    for _ in range(scrolls):
        if find(text):
            return
        shell("input swipe 500 1500 500 800 300")
        time.sleep(0.7)


def tap(text, scrolls=8, hold=False):
    for _ in range(scrolls + 1):
        spot = find(text)
        if spot:
            x, y = spot
            shell("input swipe %d %d %d %d 1500" % (x, y, x, y) if hold else "input tap %d %d" % (x, y))
            time.sleep(1)
            return
        shell("input swipe 500 1500 500 800 300")
        time.sleep(0.7)
    shot("missing")
    raise RuntimeError("Not on screen: " + text)


def confirm(title, value):
    print("OK    " if value else "FAILED", title, flush=True)
    if not value:
        failures.append(title)
        shot("failed")


def crashes(log, app):
    """Crash reports of [app] found in a logcat text."""
    found = re.findall(r"FATAL EXCEPTION.*(?:\n.*){12}", log)
    return [crash for crash in found if app in crash]


def write_key():
    """Types a fake Gemini key on the installation screen."""
    reach("Enregistrer la clé")
    field = [n for n in nodes() if n.get("class") == "android.widget.EditText"]
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", field[0].get("bounds")))
    shell("input tap %d %d" % ((x1 + x2) // 2, (y1 + y2) // 2))
    shell("input text not-a-real-key")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1)
    tap("Enregistrer la clé")
    time.sleep(2)
