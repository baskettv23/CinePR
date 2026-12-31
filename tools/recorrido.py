"""Recorre CinePR en el emulador por adb. Falla si la app se cierra o no aparece un texto esperado."""
import os
import re
import subprocess
import sys
import time

APK = "app/build/outputs/apk/debug/app-debug.apk"
PKG = "com.cinepr.app"
OUT = "capturas"
os.makedirs(OUT, exist_ok=True)


def adb(*a, binary=False):
    r = subprocess.run(["adb", *a], capture_output=True)
    return r.stdout if binary else r.stdout.decode(errors="replace")


def shot(name):
    with open(f"{OUT}/{name}.png", "wb") as f:
        f.write(adb("exec-out", "screencap", "-p", binary=True))
    print("captura", name, flush=True)


def nodes():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml = adb("shell", "cat", "/sdcard/ui.xml")
    for m in re.finditer(r"<node [^>]*>", xml):
        n = m[0]
        t = re.search(r' text="([^"]*)"', n)[1] or re.search(r'content-desc="([^"]*)"', n)[1]
        b = list(map(int, re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"', n).groups()))
        yield t, ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2), "EditText" in n


def find(text, timeout=20):
    end = time.time() + timeout
    while time.time() < end:
        # Primero el texto exacto: una explicación puede citar el nombre de un botón.
        seen = list(nodes())
        for t, c, _ in [n for n in seen if n[0] == text] + seen:
            if text in t:
                return c
        time.sleep(1)
    shot("fallo")
    open(f"{OUT}/logcat.txt", "w").write(adb("logcat", "-d", "-t", "3000"))
    sys.exit(f"No aparece «{text}». En pantalla: {[t for t, _, _ in nodes() if t][:40]}")


def tap(text):
    x, y = find(text)
    adb("shell", "input", "tap", str(x), str(y))
    time.sleep(2.5)


def key(*codes):
    for c in codes:
        adb("shell", "input", "keyevent", c)
        time.sleep(0.9)


def back():
    key("KEYCODE_BACK")
    time.sleep(1.5)


adb("shell", "settings", "put", "global", "hide_error_dialogs", "1")
time.sleep(20)
print(adb("install", "-r", APK))
adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "0")
adb("logcat", "-c")
adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16)
find("PELÍCULAS", 60)
time.sleep(4)
shot("01-rueda")
adb("shell", "input", "swipe", "800", "1200", "560", "1200", "900")
shot("02-rueda-girando")
time.sleep(1)
adb("shell", "am", "force-stop", PKG)
adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16)
find("PELÍCULAS", 40)
time.sleep(2)

adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")


def in_player():
    return "PlayerActivity" in adb("shell", "dumpsys", "activity", "activities").split("ResumedActivity")[1][:200]


def focused():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml = adb("shell", "cat", "/sdcard/ui.xml")
    out = [m[0] for m in re.finditer(r"<node [^>]*>", xml) if ' focused="true"' in m[0]]
    if not out: return "nada"
    m = out[-1]; i = xml.index(m)
    names = re.findall(r'(?:text|content-desc)="([^"]+)"', xml[i:i + 1500])
    return (names[0] if names else "?") + " " + re.search(r'bounds="([^"]*)"', m)[1]



# Cartelera del cine.
def open_cinema():
    adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16); find("PELÍCULAS", 40); time.sleep(2)
    for _ in range(16):
        if any(t == "CARTELERA" and abs(c[0] - WIDE // 2) < 260 for t, c, _ in nodes()): break
        key("KEYCODE_DPAD_RIGHT"); time.sleep(1)
    time.sleep(2); shot(f"70-cartelera-rueda-{WIDE}"); key("KEYCODE_DPAD_CENTER"); find("Próximamente"); time.sleep(5)


WIDE = 1080
open_cinema(); shot("71-proximas"); names = [t for t, _, _ in nodes() if t]; print("cine", names, flush=True)
assert "Entre estrellas" in names and not any(t.startswith("Robots") for t in names) and "Mañana" in names, names
tap("Entre estrellas"); find("Volver"); time.sleep(4); shot("73-ficha-tmdb"); back(); find("Próximamente")
adb("shell", "input", "swipe", "500", "1700", "500", "900", "500"); time.sleep(1.5)
tap("La esquina"); find("Actriz de prueba"); shot("72-ficha-del-cine"); tap("Cerrar")
adb("shell", "input", "swipe", "500", "900", "500", "1900", "300"); time.sleep(1.5)
tap("Tandas"); find("3:00 PM"); shot("74-tandas"); names = [t for t, _, _ in nodes() if t]; assert any(t.startswith("Robots de playa") for t in names), names
back()

adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "320"); adb("shell", "settings", "put", "system", "accelerometer_rotation", "0"); WIDE = 1920
open_cinema(); shot("75-tv-proximas"); seen = []
for n in range(6):
    key("KEYCODE_DPAD_DOWN"); time.sleep(0.6); seen.append(focused())
print("foco cine", seen, flush=True); shot("76-tv-foco"); assert len(set(seen)) > 2, seen
for _ in range(8): key("KEYCODE_DPAD_UP")
back()
log = adb("logcat", "-d")
open(f"{OUT}/logcat.txt", "w").write(log[-400000:])
# Solo cuentan los cierres de la app: a veces el que falla es uiautomator.
if f"Process: {PKG}" in log:
    i = log.index(f"Process: {PKG}")
    sys.exit("La app se cerró:\n" + log[i:i + 3000])
print("Recorrido completo sin cierres")
