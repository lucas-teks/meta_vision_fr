"""Installs the four APKs of the visit over each other and checks that nothing is lost.

Usage: updates.py <1-PRINCIPALE.apk> <2-ALTERNATIVE-SDK.apk> <3-ORIGINE.apk> <4-RETOUR-PRINCIPALE.apk>
Runs without glasses: it is about the settings and the key, not about what the versions can do.
"""
import re
import sys
import time

from phone import adb, confirm, crashes, failures, find, out, reach, shell, shot, tap, write_key

APP = "fr.mvfr.assistant"
CODE = "com.keonyrus.tupovision"
SETTINGS = "/data/data/%s/shared_prefs/settings.xml" % APP
# Chosen on purpose, unlike any default, next to what the first start writes by itself.
CHOSEN = ['name="wake_word">maison<', 'name="silence_minutes" value="5"', 'name="standby_wanted" value="true"',
          'name="setup_done" value="true"']
WRITTEN = ['name="language">fr-FR<', 'name="live_mode" value="true"', 'name="continuous_video" value="true"',
           'name="gemini_live_video" value="true"', 'name="voice_control" value="false"']


def code():
    return int(re.search(r"versionCode=(\d+)", shell("dumpsys package " + APP)).group(1))


def kept(version, expected):
    content = shell("cat " + SETTINGS, check=False)
    lost = [line for line in expected if line not in content]
    confirm("%s keeps every setting %s" % (version, lost or ""), not lost)


def invited(seconds=60):
    """Android delivers the news of an update late on an emulator that has only just started."""
    end = time.time() + seconds
    while time.time() < end:
        if "Appuyez ici pour réactiver" in shell("dumpsys notification --noredact", check=False):
            return True
        time.sleep(2)
    return False


def open_app():
    shell("am start -W -n %s/%s.MainActivity" % (APP, CODE))
    time.sleep(6)


def run(principal, alternative, original, back):
    shell("settings put system screen_off_timeout 1800000")
    adb("root", check=False)
    time.sleep(3)
    adb("wait-for-device")
    adb("install", "-g", principal, timeout=300)
    shell("cmd locale set-app-locales %s --locales fr-FR" % APP, check=False)
    first = last = code()
    open_app()
    kept("a new installation", WRITTEN)
    write_key()
    shot("1-principale")
    shell("am force-stop " + APP)
    extra = ('<string name="wake_word">maison</string><int name="silence_minutes" value="5" />'
             '<boolean name="standby_wanted" value="true" /><boolean name="setup_done" value="true" />')
    shell("sed 's#</map>#%s</map>#' %s > /data/local/tmp/s.xml && cat /data/local/tmp/s.xml > %s" % (extra, SETTINGS, SETTINGS))
    open_app()
    kept("version 1", CHOSEN + WRITTEN)

    for name, apk in (("2-alternative", alternative), ("3-origine", original), ("4-retour", back)):
        adb("install", "-r", apk, timeout=300)
        confirm(name + " installs over the previous one", code() > last)
        last = code()
        ours = name != "3-origine"
        if ours:
            confirm(name + " invites to switch on again", invited())
        open_app()
        confirm(name + " runs", bool(shell("pidof " + APP, check=False).strip()))
        shot(name)
        kept(name, CHOSEN + WRITTEN)
        if ours:
            confirm(name + " waits for the glasses again", bool(find("En attente des lunettes")))
            tap("Réglages avancés", scrolls=0, hold=True)
            reach("Clé Gemini enregistrée")
            confirm(name + " still has the key", bool(find("Clé Gemini enregistrée")))
            shell("input keyevent KEYCODE_BACK")
        else:
            tap("Settings", scrolls=0)
            reach("API key saved")
            confirm(name + " still has the key", bool(find("API key saved")))
        shot(name + "-cle")

    refused = adb("install", "-r", principal, check=False, timeout=300)
    confirm("an older number is refused", code() == last > first)
    print("      ", refused.strip()[:200])
    kept("the refusal", CHOSEN + WRITTEN)


try:
    run(*sys.argv[1:5])
except Exception as error:  # Everything gathered so far is still worth keeping.
    print("FAILED", error, flush=True)
    failures.append(str(error))
    shot("stopped")
finally:
    log = adb("logcat", "-d", check=False, timeout=120)
    (out / "logcat.txt").write_text(log)
for crash in crashes(log, APP)[:3]:
    print(crash)
    failures.append("crash")
print("\n%d failure(s)" % len(failures), *failures, sep="\n- ")
sys.exit(1 if failures else 0)
