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

def film(name):
    adb("shell", "am", "force-stop", PKG)
    r = subprocess.Popen(["adb", "shell", "screenrecord", "--time-limit", "9", "/sdcard/i.mp4"]); time.sleep(1.5)
    adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); r.wait(); time.sleep(1)
    adb("pull", "/sdcard/i.mp4", "/tmp/i.mp4")
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", "/tmp/i.mp4", "-vf", "fps=4,scale=400:-2,tile=6x6", "-frames:v", "1", f"{OUT}/{name}.png"])


def in_player():
    return "PlayerActivity" in adb("shell", "dumpsys", "activity", "activities").split("ResumedActivity")[1][:200]


def texts():
    return [t for t, _, _ in nodes() if t]


def crash():
    log = adb("logcat", "-d", "-s", "AndroidRuntime:E"); print("CAIDA " + log[-1500:] if PKG in log else "sin caidas", flush=True)


film("a-entrada-movil"); crash(); find("PELÍCULAS", 40)
for _ in range(16):
    key("KEYCODE_DPAD_CENTER"); time.sleep(2)
    if any("Aspecto" in t for t in texts()): break
    back(); find("PELÍCULAS" if _ > 99 else "Danny Mamba"); key("KEYCODE_DPAD_LEFT"); time.sleep(1.5)
shot("b-aspecto"); tap("Puerto Rico"); time.sleep(1); shot("c-aspecto-pr"); adb("shell", "input", "swipe", "500", "1900", "500", "500", "500"); time.sleep(1); shot("d-interruptores")
tap("Fuentes"); find("Añadir fuente"); field = next(c for _, c, e in nodes() if e); adb("shell", "input", "tap", *map(str, field)); time.sleep(1)
adb("shell", "input", "text", "http://10.0.2.2:8099/addon/manifest.json"); key("KEYCODE_ENTER"); find("Addon de prueba añadida")
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); find("PELÍCULAS", 40); time.sleep(4); shot("e-rueda-pr")
tap("PELÍCULAS"); find("Tendencias"); time.sleep(2); tap("La marea alta"); find("Buscar fuentes"); tap("Buscar fuentes"); find("resultados"); tap("HLS"); time.sleep(12); assert in_player(), "no abre"
key("KEYCODE_DPAD_CENTER", "KEYCODE_DPAD_CENTER"); time.sleep(1); key("KEYCODE_DPAD_UP", *["KEYCODE_DPAD_RIGHT"] * 4); shot("f-boton-apagado"); key("KEYCODE_DPAD_CENTER"); time.sleep(1); shot("g-opciones"); key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_CENTER"); t0 = time.time()
time.sleep(2); shot("h-apagado-puesto"); time.sleep(max(0, 38 - time.time() + t0)); shot("i-aviso"); assert in_player()
time.sleep(max(0, 66 - time.time() + t0)); assert not in_player(), "No se detuvo"; print("APAGADO ok", flush=True); crash()
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); find("PELÍCULAS", 40); time.sleep(4); tap("PELÍCULAS"); find("Porque viste La marea alta"); time.sleep(3); shot("j-porque-viste")
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity", "--ei", "reposo", "10"); find("PELÍCULAS", 40); time.sleep(20); shot("k-protector-movil")
adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "320"); adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
film("l-entrada-tv"); find("PELÍCULAS", 40); time.sleep(3); shot("m-rueda-tv"); time.sleep(8); shot("n-rueda-tv2"); time.sleep(8); shot("o-rueda-tv3")
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity", "--ei", "reposo", "10"); find("PELÍCULAS", 40); time.sleep(20); shot("p-protector-tv"); time.sleep(13); shot("q-protector-tv2"); time.sleep(13); shot("r-protector-tv3")
key("KEYCODE_DPAD_CENTER"); time.sleep(1.5); shot("s-tras-protector"); assert any("PELÍCULAS" in t for t in texts()) and not any("Tendencias" == t for t in texts()), "La tecla pasó a lo de detrás"
crash(); print("CORTO ok", flush=True)
