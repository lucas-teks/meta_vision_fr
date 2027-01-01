"""Drives the simulation app on an emulator. Proves nothing about real glasses or a real phone.

Usage: smoke.py <simulation.apk> <output folder>
"""
import re
import subprocess
import sys
import time
from pathlib import Path
from xml.etree import ElementTree

APP = "fr.mvfr.assistant.sim"
CODE = "com.keonyrus.tupovision"
apk, out = sys.argv[1], Path(sys.argv[2])
out.mkdir(parents=True, exist_ok=True)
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


def journal():
    return shell("run-as %s cat files/journal.txt" % APP, check=False)


def expect(title, pattern, since, seconds=30):
    """Waits for a journal line added after [since] characters."""
    end = time.time() + seconds
    while time.time() < end:
        if re.search(pattern, journal()[since:]):
            print("OK    ", title, flush=True)
            return True
        time.sleep(1)
    print("FAILED", title, "| expected", pattern, flush=True)
    failures.append(title)
    shot("failed")
    return False


def mark():
    return len(journal())


def act(name):
    shell("am broadcast -n %s/%s.SimulationReceiver --es act %s" % (APP, CODE, name))


def service():
    return "isForeground=true" in shell("dumpsys activity services " + APP, check=False)


def confirm(title, value):
    print("OK    " if value else "FAILED", title, flush=True)
    if not value:
        failures.append(title)
        shot("failed")


def notification():
    return shell("dumpsys notification --noredact", check=False)


def open_app():
    shell("am start -W -n %s/%s.MainActivity" % (APP, CODE))
    time.sleep(3)


def run():
    shell("settings put system screen_off_timeout 1800000")
    adb("install", "-r", "-g", apk, timeout=300)
    shell("cmd locale set-app-locales %s --locales fr-FR" % APP, check=False)
    adb("logcat", "-c", check=False)
    shell("am broadcast -n %s/%s.SimulationReceiver --es live ws://10.0.2.2:8765" % (APP, CODE))
    open_app()
    shot("installation")
    expect("simulated glasses connect", "Lunettes connectées", 0, 60)
    reach("Enregistrer la clé")
    field = [n for n in nodes() if n.get("class") == "android.widget.EditText"]
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", field[0].get("bounds")))
    shell("input tap %d %d" % ((x1 + x2) // 2, (y1 + y2) // 2))
    shell("input text not-a-real-key")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(1)
    tap("Enregistrer la clé")
    time.sleep(2)
    shot("accueil-desactive")

    at = mark()
    tap("Activer", scrolls=0)
    expect("standby switches on", "Veille activée", at)
    shell("am broadcast -n %s/%s.SimulationReceiver --es live ws://10.0.2.2:8765" % (APP, CODE))
    expect("double-tap becomes available", "TAP OPERATIONAL", at)
    expect("readiness is announced", "SIGN_READY", at)
    confirm("service in the foreground", service())
    time.sleep(1)
    shot("accueil-pret")

    at = mark()
    act("TAP")
    expect("double-tap starts a conversation", "Conversation active", at, 60)
    expect("video reaches the assistant", "VIDEO true", at, 30)
    expect("microphone is open", "MICROPHONE", at, 20)
    shot("accueil-conversation")
    time.sleep(2)
    at = mark()
    act("TAP")
    expect("double-tap stops it", "Conversation terminée", at)
    expect("standby returns", "TAP OPERATIONAL", at)

    at = mark()
    act("TAP")
    expect("second conversation", "Conversation active", at, 60)
    at = mark()
    act("FOLD")
    act("OFF")
    expect("case during a conversation ends it", "Conversation terminée", at)
    expect("glasses are seen as away", "Lunettes déconnectées", at)
    time.sleep(2)
    confirm("service survives the case", service())
    shot("accueil-attente")
    at = mark()
    act("ON")
    act("UNFOLD")
    act("DON")
    expect("glasses come back", "Lunettes connectées", at, 60)
    expect("gestures come back", "TAP OPERATIONAL", at, 60)
    time.sleep(5)
    confirm("no conversation restarts by itself", "Conversation demandée" not in journal()[at:])

    shell("input keyevent KEYCODE_SLEEP")
    time.sleep(3)
    at = mark()
    act("TAP")
    expect("start with the screen off", "Conversation active", at, 60)
    time.sleep(4)
    at = mark()
    act("SINGLE")
    expect("a single tap ends it", "Conversation terminée", at)
    shell("input keyevent KEYCODE_WAKEUP")
    shell("wm dismiss-keyguard", check=False)

    open_app()
    tap("Réglages avancés", scrolls=0, hold=True)
    shot("reglages")
    for index in range(7):
        shell("input swipe 500 1700 500 500 400")
        time.sleep(0.7)
        shot("reglages-%d" % (index + 2))
    for _ in range(9):
        shell("input swipe 500 500 500 1900 150")
    tap("Diagnostic")
    time.sleep(2)
    shot("diagnostic")
    for index in range(5):
        shell("input swipe 500 1700 500 500 400")
        time.sleep(0.7)
        shot("diagnostic-%d" % (index + 2))

    shell("cmd statusbar expand-notifications")
    time.sleep(2)
    shot("notification")
    shell("cmd statusbar collapse")

    # A process killed by the phone loses the address of the local server, as it should.
    pid = shell("pidof " + APP).strip()
    shell("input keyevent KEYCODE_HOME")
    shell("run-as %s kill -9 %s" % (APP, pid), check=False)
    time.sleep(12)
    confirm("a killed assistant offers to come back", "Appuyez ici pour réactiver" in notification())

    at = mark()
    open_app()
    expect("opening the app restores standby", "Veille activée", at)
    adb("reboot", check=False)
    time.sleep(20)
    adb("wait-for-device", timeout=240)
    for _ in range(90):
        if shell("getprop sys.boot_completed", check=False).strip() == "1":
            break
        time.sleep(2)
    time.sleep(25)
    confirm("a restarted phone offers to switch on", "Votre téléphone a redémarré" in notification())
    confirm("nothing runs before a tap", not service())
    shell("wm dismiss-keyguard", check=False)
    shell("cmd statusbar expand-notifications")
    time.sleep(3)
    shot("redemarrage")
    at = mark()
    tap("Activer", scrolls=0)
    expect("the notification restores standby", "Veille activée", at)
    time.sleep(2)
    confirm("service restored from the notification", service())
    shell("cmd statusbar collapse")


try:
    run()
except Exception as error:  # Everything gathered so far is still worth keeping.
    print("FAILED", error, flush=True)
    failures.append(str(error))
    shot("stopped")
finally:
    (out / "journal.txt").write_text(journal())
    (out / "logcat.txt").write_text(adb("logcat", "-d", check=False, timeout=120))
    (out / "notification.txt").write_text(notification())
crashed = re.findall(r"FATAL EXCEPTION.*(?:\n.*){12}", (out / "logcat.txt").read_text())
for crash in [c for c in crashed if APP in c][:3]:
    print(crash)
    failures.append("crash")
print("\n%d failure(s)" % len(failures), *failures, sep="\n- ")
sys.exit(1 if failures else 0)
