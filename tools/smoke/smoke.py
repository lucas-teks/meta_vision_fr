"""Drives the simulation app on an emulator. Proves nothing about real glasses or a real phone.

Usage: smoke.py <simulation.apk>
"""
import re
import sys
import time

from phone import adb, confirm, crashes, failures, find, out, shell, shot, tap, write_key

APP = "fr.mvfr.assistant.sim"
CODE = "com.keonyrus.tupovision"
apk = sys.argv[1]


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
    at = mark()
    write_key()
    expect("Google itself answers and refuses the fake key", "liste refusée, HTTP 40", at, 40)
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

    # The emulator has no Bluetooth sound, so the key must arrive and then be refused.
    time.sleep(2)
    at = mark()
    shell("cmd media_session dispatch next")
    expect("a headset key reaches the app", "Touche reçue · MEDIA_NEXT", at)
    expect("it is refused without glasses sound", "Geste ignoré · MEDIA son hors des lunettes", at)

    time.sleep(2)  # A gesture right after a stop counts as its echo.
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
    confirm("the screen waits for the glasses, without an error", bool(find("En attente des lunettes")))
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
    tap("Prévenir sans attendre", scrolls=14)
    shot("reglages-prevenir")
    for _ in range(9):
        shell("input swipe 500 500 500 1900 150")
    tap("Diagnostic")
    time.sleep(2)
    shot("diagnostic")
    for index in range(5):
        shell("input swipe 500 1700 500 500 400")
        time.sleep(0.7)
        shot("diagnostic-%d" % (index + 2))

    for _ in range(2):
        shell("input keyevent KEYCODE_BACK")
        time.sleep(1)
    shell("settings put system font_scale 2.0")
    time.sleep(3)
    shot("accueil-grande-police")
    confirm("the main button fits in the largest print", bool(find("Parler")))
    shell("settings put system font_scale 1.0")
    time.sleep(2)

    server = out / "server.txt"
    confirm("the assistant waits for a question unless told otherwise", "proactiveVideo" not in server.read_text())
    at = mark()
    act("TAP")
    expect("a conversation starts with the assistant free to speak first", "peut parler en premier", at, 60)
    expect("it is accepted", "Conversation active", at, 60)
    confirm("Gemini is asked for proactive video", "'proactiveVideo': True" in server.read_text())
    time.sleep(2)
    at = mark()
    act("TAP")
    expect("it stops as usual", "Conversation terminée", at)
    time.sleep(2)

    shell("cmd connectivity airplane-mode enable")
    time.sleep(4)
    at = mark()
    tap("Réglages avancés", scrolls=0, hold=True)
    tap("Actualiser la liste")
    expect("a missing network is named, with its detail", "liste non lue.*\\n.*aucun réseau", at, 40)
    time.sleep(1)
    shot("reglages-sans-reseau")
    confirm("the advice is on screen", bool(find("Détail :")))
    shell("cmd connectivity airplane-mode disable")
    shell("input keyevent KEYCODE_BACK")
    time.sleep(8)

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
    # Android tells apps about the restart one after the other, sometimes half a minute late.
    offer = "Votre téléphone a redémarré"
    for _ in range(30):
        if offer in notification():
            break
        time.sleep(3)
    confirm("a restarted phone offers to switch on", offer in notification())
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
for crash in crashes((out / "logcat.txt").read_text(), APP)[:3]:
    print(crash)
    failures.append("crash")
print("\n%d failure(s)" % len(failures), *failures, sep="\n- ")
sys.exit(1 if failures else 0)
