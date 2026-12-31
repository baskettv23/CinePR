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

tap("PELÍCULAS"); find("Tendencias"); time.sleep(3); shot("03-peliculas")
tap("La marea alta"); find("Buscar fuentes"); time.sleep(3); shot("04-ficha")
tap("Buscar fuentes"); find("No tienes fuentes activas"); shot("05-sin-fuentes")
tap("Ir a Fuentes"); find("Añadir fuente")
field = next(c for _, c, e in nodes() if e)
adb("shell", "input", "tap", *map(str, field)); time.sleep(1)
adb("shell", "input", "text", "http://10.0.2.2:8099/addon/manifest.json"); key("KEYCODE_ENTER")
find("Addon de prueba añadida"); time.sleep(1); shot("06-fuentes")
back()
if any("Añadir fuente" in t for t, _, _ in nodes()):
    back()
tap("Volver"); tap("Buscar fuentes"); find("resultados"); time.sleep(1); shot("07-resultados")
adb("shell", "settings", "put", "secure", "immersive_mode_confirmations", "confirmed")


def focused():
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml = adb("shell", "cat", "/sdcard/ui.xml")
    out = [m[0] for m in re.finditer(r"<node [^>]*>", xml) if ' focused="true"' in m[0]]
    if not out: return "nada"
    m = out[-1]; i = xml.index(m)
    names = re.findall(r'(?:text|content-desc)="([^"]+)"', xml[i:i + 1500])
    return (names[0] if names else "?") + " " + re.search(r'bounds="([^"]*)"', m)[1]


def in_player():
    return "PlayerActivity" in adb("shell", "dumpsys", "activity", "activities").split("ResumedActivity")[1][:200]


# Un torrent sin servicio: primero avisa; activado en Ajustes, lo baja de verdad y lo reproduce.
adb("shell", "input", "swipe", "500", "1900", "500", "900", "500"); time.sleep(1.5)
tap("COMPARTIDO"); shot("08-torrent-sin-debrid"); tap("Conectar"); find("Real-Debrid")
for _ in range(2):
    adb("shell", "input", "swipe", "500", "1900", "500", "600", "500"); time.sleep(1)
find("Torrents sin servicio")
# El título y el interruptor se llaman igual; el interruptor va detrás.
x, y = [c for t, c, _ in nodes() if t == "Torrents sin servicio"][-1]
adb("shell", "input", "tap", str(x), str(y)); time.sleep(2)
if not any("Antes de activarlo" in t for t, _, _ in nodes()):
    sys.exit("El interruptor no pidió confirmación")
shot("63-torrents-aviso"); tap("Activar")
# Con TorBox conectado, «Torrents directos» debe seguir bajándolo con este equipo.
adb("shell", "input", "tap", *map(str, [c for _, c, e in nodes() if e][-1])); time.sleep(1)
adb("shell", "input", "text", "clavedeprueba"); time.sleep(1); back()
adb("shell", "input", "tap", *map(str, [c for t, c, _ in nodes() if t == "Guardar y validar"][-1]))
find("prueba@ejemplo.com")
adb("shell", "input", "swipe", "500", "1900", "500", "600", "500"); time.sleep(1.5)
find("Usar primero"); shot("67-usar-primero"); tap("Torrents directos"); shot("68-torrents-directos")
assert any(t == "Torrents directos, elegido" for t, _, _ in nodes()), "No quedó elegido"
back(); find("COMPARTIDO")
tap("COMPARTIDO"); shot("64-torrent-cargando")
for _ in range(20):
    if in_player():
        break
    time.sleep(2)
else:
    shot("fallo"); sys.exit("El torrent no empezó: " + open("/tmp/mock.log").read()[-600:])
log = open("/tmp/mock.log").read(); print(log[-600:], flush=True); assert "conexión 2" in log, "No se volvió a conectar"
time.sleep(3); shot("72-funcion-de-cine"); time.sleep(3); shot("73-funcion-titulo"); time.sleep(9); shot("65-torrent-reproduce")
key("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT"); time.sleep(5); shot("66-torrent-adelantado"); assert in_player(), "Se cerró al adelantar"
back(); time.sleep(4)
if in_player():
    back(); time.sleep(3)
find("COMPARTIDO")
adb("shell", "input", "swipe", "500", "700", "500", "2000", "300"); time.sleep(1.5)
# El primero está roto: el reproductor debe pasar solo al siguiente enlace, con subtítulos en español.
tap("ROTO"); time.sleep(16); shot("09-reproductor-tras-fallo")


assert in_player(), "El reproductor se cerró tras el enlace roto"
# Subtítulos: en pausa, adelantarlos 5 s debe enseñar ya el siguiente; luego aspecto. Atrás cierra solo el panel.
# uiautomator no siempre puede leer el reproductor: se maneja con flechas y se comprueba en las capturas.
key("KEYCODE_DPAD_CENTER", "KEYCODE_DPAD_CENTER"); time.sleep(1)
key("KEYCODE_DPAD_UP"); shot("48b-subs-foco"); key("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_CENTER"); time.sleep(2); shot("49-subs-panel")
key("KEYCODE_DPAD_LEFT")
adb("shell", "input", "keyevent", *["KEYCODE_DPAD_CENTER"] * 20); time.sleep(2); shot("50-subs-adelantados")
key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_CENTER", "KEYCODE_DPAD_CENTER", "KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_CENTER", "KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_CENTER"); time.sleep(1); shot("51-subs-aspecto")
key("KEYCODE_BACK"); time.sleep(1); assert in_player(), "Atrás cerró el vídeo en vez del panel"
key("KEYCODE_DPAD_CENTER", "KEYCODE_DPAD_CENTER"); time.sleep(6); shot("52-subs-reproduciendo")
# En pausa y sin tocar nada sale la tarjeta; «atrás» la quita sin salir del vídeo.
key("KEYCODE_MEDIA_PAUSE"); time.sleep(13); shot("74-pausa"); key("KEYCODE_BACK"); time.sleep(1.5); shot("74b-tras-pausa"); assert in_player(), "Atrás cerró el vídeo en vez de la tarjeta"
while in_player():
    back()
time.sleep(2)
# Según lo que tarde en cerrarse el vídeo, queda en los resultados, en la ficha o en la lista.
if any("resultados" in t for t, _, _ in nodes()):
    back()
elif not any("Buscar fuentes" in t for t, _, _ in nodes()):
    tap("La marea alta")
find("Buscar fuentes")
adb("shell", "input", "swipe", "500", "1800", "500", "700", "400"); time.sleep(1.5)
tap("Actor 0"); find("títulos"); time.sleep(2); shot("32-actor"); back(); back()
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16); find("PELÍCULAS", 40); time.sleep(2)
find("CONTINUAR"); shot("59-continuar"); key("KEYCODE_DPAD_CENTER"); time.sleep(12); shot("60-continuar-reproduce")
assert in_player(), "Continuar no puso el vídeo"
# Un solo «atrás» debe volver al menú, no a la lista de enlaces ni fuera de la app.
back(); time.sleep(5)
find("CONTINUAR"); time.sleep(1); shot("61-continuar-al-volver")
# Serie: al acabar el primer episodio debe empezar solo el segundo.
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16); find("PELÍCULAS", 40); time.sleep(2)
key("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT"); time.sleep(1); key("KEYCODE_DPAD_CENTER"); find("Tendencias"); time.sleep(2); tap("La marea alta"); find("Temporada 1"); time.sleep(1)
adb("shell", "input", "swipe", "500", "1800", "500", "900", "400"); time.sleep(1.5)
tap("1. Capítulo 1"); find("resultados"); tap("HLS"); time.sleep(47); shot("33-anuncio-siguiente"); time.sleep(28); shot("34-segundo-episodio")
assert in_player(), "No siguió con el segundo episodio"
key("KEYCODE_DPAD_CENTER"); shot("35-titulo-e2")
while in_player():
    back()
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16); find("PELÍCULAS", 40); time.sleep(2)
find("T1 E2"); shot("62-continuar-serie"); key("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT"); time.sleep(2); find("SAGAS"); key("KEYCODE_DPAD_CENTER")
find("Universo Marvel", 40); find(" películas", 40); time.sleep(3); shot("27-sagas")
y = str(find("Acción")[1])
for _ in range(8):
    if any(t.startswith("Terror") for t, _, _ in nodes()):
        break
    adb("shell", "input", "swipe", "800", y, "450", y, "900"); time.sleep(1.5)
tap("Terror"); time.sleep(5); shot("28-sagas-terror"); tap("El Conjuro"); find("en orden"); time.sleep(3); shot("29-saga")
tap("La marea alta") if any("La marea alta" in t for t, _, _ in nodes()) else tap("Doce faros"); find("Saga completa"); tap("Marcar vista"); shot("30-ficha-con-saga"); back(); find("Viste 1 de"); shot("36-saga-progreso"); back(); back()
find("SAGAS"); key("KEYCODE_DPAD_RIGHT"); time.sleep(2); key("KEYCODE_DPAD_CENTER"); find("Girar otra vez"); time.sleep(5); shot("37-ruleta"); back()
key("KEYCODE_DPAD_RIGHT"); time.sleep(2); find("LISTAS"); shot("21-rueda-listas")
key("KEYCODE_DPAD_CENTER"); find("Estrenos: películas"); time.sleep(4); shot("22-listas")
tap("Ver todo"); time.sleep(4); shot("23-lista-completa")
adb("shell", "input", "swipe", "500", "1900", "500", "300", "250"); time.sleep(3)
adb("shell", "input", "swipe", "500", "1900", "500", "300", "250"); time.sleep(3); shot("24-lista-mas"); back(); find("Estrenos: películas")
tap("Doce faros"); find("Buscar fuentes"); time.sleep(2); shot("25-ficha-desde-lista"); back(); back()
find("LISTAS")
tap("Actualizar"); time.sleep(6); shot("10-actualizar"); tap("Cerrar")
# Estrenos, pasar datos por QR (el emulador se los manda a sí mismo) y perfil de niños.
key("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT"); find("ESTRENOS"); key("KEYCODE_DPAD_CENTER"); find("T3 E4", 30); time.sleep(2); shot("38-estrenos"); back()
key("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT"); find("AJUSTES"); key("KEYCODE_DPAD_CENTER"); find("Aspecto")
y = str(find("Aspecto")[1])
for _ in range(2):
    adb("shell", "input", "swipe", "950", y, "250", y, "600"); time.sleep(1.5)
tap("Pasar a la TV"); tap("Recibir aquí"); find("Código QR"); shot("39-qr")
h, p, k = re.findall(r"CinePR-QR: http://([\d.]+):(\d+)/#(\w+)", adb("logcat", "-d", "-s", "CinePR-QR"))[-1]
adb("shell", f"am start -a android.intent.action.VIEW -d 'cinepr://enviar?h={h}&p={p}&k={k}' {PKG}")
tap("Enviar ahora"); find("Enviado"); shot("40-enviado"); back(); find("Recibido"); shot("41-recibido"); back(); back()
tap("Perfil:"); tap("Para niños"); shot("42-perfiles"); tap("Crear perfil")
for d in "1234":
    tap(d)
tap("Niños"); find("PELÍCULAS"); time.sleep(2); shot("43-rueda-ninos")
tap("Perfil: Niños"); tap("Principal"); find("PIN para salir")
for d in "1111":
    tap(d)
find("Ese no es el PIN"); shot("44-pin")
for d in "1234":
    tap(d)
find("Actualizar")

# Colecciones: se importan de un JSON con la forma de los de Nuvio.
def open_collections(lo, hi):
    adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16); find("PELÍCULAS", 40); time.sleep(2)
    for _ in range(9):
        if any(t == "COLECCIONES" and lo < c[0] < hi for t, c, _ in nodes()):
            break
        key("KEYCODE_DPAD_RIGHT"); time.sleep(1)
    shot(f"77-colecciones-rueda-{hi}"); key("KEYCODE_DPAD_CENTER"); time.sleep(3)


open_collections(200, 780); find("Trae tus colecciones"); shot("77-importar")
tap("Traer las de Kaptain"); find("Servicios de streaming", 40); time.sleep(3); shot("78-colecciones")
assert not any("Perdido" in t or "Premios" in t for t, _, _ in nodes())
tap("Acción"); find("Películas populares"); time.sleep(3); shot("78-carpeta"); tap("Series nuevas"); time.sleep(3); shot("78-carpeta-series"); tap("Volver"); find("Géneros")
tap("Importar"); find("4 colecciones, 35 carpetas"); find("Otras 2 carpetas no se muestran"); shot("78-gestion"); tap("Volver"); find("Géneros")
adb("shell", "input", "swipe", "500", "1700", "500", "700", "400"); time.sleep(1.5); find("Directores"); tap("Directora Rosa"); find("Mejor valoradas"); time.sleep(3); shot("78-directora"); tap("Volver"); find("Directores")
# Deportes: marcadores, lista del usuario con solo los deportes, y un canal en directo.
def open_sports():
    adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16); find("PELÍCULAS", 40); time.sleep(2)
    for _ in range(4):
        if any(t == "DEPORTES" and 300 < c[0] < 780 for t, c, _ in nodes()):
            break
        key("KEYCODE_DPAD_RIGHT"); time.sleep(1)
    shot("80-rueda-deportes"); key("KEYCODE_DPAD_CENTER"); find("En vivo ahora")


def write(label, text):
    adb("shell", "input", "tap", *map(str, find(label))); time.sleep(1); adb("shell", "input", "text", "'" + text + "'"); time.sleep(1)


open_sports(); time.sleep(2); shot("81-deportes-sin-lista")
tap("Canales"); find("Añade tu lista"); shot("82-lista-vacia")
write("Enlace de la lista", "http://10.0.2.2:8099/lista.m3u"); key("KEYCODE_ENTER")
find("7 canales de deportes", 40); find("8,012 canales"); shot("83-lista-guardada")
adb("shell", "input", "swipe", "500", "1500", "500", "900", "400"); time.sleep(1.5)
tap("Usuario y clave"); write("Servidor", "10.0.2.2:8099"); write("Usuario", "prueba"); write("Clave", "mala"); key("KEYCODE_ENTER"); find("no acepta ese usuario"); shot("84-clave-mala")
tap("Volver"); tap("Canales"); find("Cambiar por otra"); tap("Usuario y clave")
write("Servidor", "10.0.2.2:8099"); write("Usuario", "prueba"); write("Clave", "buena"); key("KEYCODE_ENTER"); time.sleep(5)
find("trae 12 canales"); shot("85-xtream"); tap("Volver"); find("En vivo ahora"); time.sleep(6); shot("86-deportes")
tap("Ver en vivo"); time.sleep(8); assert in_player(), "El canal no se abrió"; shot("87-canal"); back(); time.sleep(3)
if in_player():
    back(); time.sleep(2)
find("En vivo ahora")
adb("shell", "input", "swipe", "500", "1800", "500", "700", "400"); time.sleep(1.5); shot("88-deportes-abajo")
adb("shell", "input", "swipe", "500", "1800", "500", "700", "400"); time.sleep(1.5); shot("89-deportes-canales"); assert not any("HBO" in t or "Película" in t for t, _, _ in nodes())
adb("shell", "input", "swipe", "500", "1800", "500", "700", "400"); time.sleep(1.5); tap("Buscar en mis canales"); find("Gol TV"); shot("90-canales"); back(); back()

adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "320"); adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16); find("PELÍCULAS", 40); time.sleep(3)
for _ in range(4):
    if any(t == "DEPORTES" and 600 < c[0] < 1300 for t, c, _ in nodes()): break
    key("KEYCODE_DPAD_RIGHT"); time.sleep(1)
shot("91-tv-rueda"); key("KEYCODE_DPAD_CENTER"); find("En vivo ahora"); time.sleep(6); shot("92-tv-deportes")
seen = []
for n in range(9):
    seen.append(focused()); print("foco deportes", seen[-1], flush=True)
    if n in (3, 5, 8): shot(f"93-tv-foco{n}")
    key("KEYCODE_DPAD_DOWN"); time.sleep(0.8)
for _ in range(14):
    if focused().startswith("Ver en vivo"): break
    key("KEYCODE_DPAD_UP"); time.sleep(0.6)
assert focused().startswith("Ver en vivo"), f"No se llega a Ver en vivo: {seen}"
key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN"); time.sleep(0.8); print("foco partido", focused(), flush=True); key("KEYCODE_DPAD_CENTER"); time.sleep(2); shot("94-tv-partido")
where = focused(); print("foco dialogo", where, flush=True); assert "ESPN 2 HD" in where, "La ventana del partido se abre sin nada marcado"; key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_CENTER"); time.sleep(12); shot("95-tv-canal-caido"); assert in_player(), "No saltó del canal caído"
seen = re.findall(r"canal (\d+)\.m3u8", open("/tmp/mock.log").read()); print("foco canales", seen, flush=True); assert "2" in seen and seen[-1] != "2", f"No saltó al siguiente: {seen}"
back(); time.sleep(3)
if in_player(): back(); time.sleep(2)
find("Deportes")

adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "320"); adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
open_collections(600, 1300); find("Géneros"); time.sleep(3); shot("79-tv-colecciones")
seen = []
for n in range(6):
    seen.append(focused()); print("foco colecciones", seen[-1], flush=True); key("KEYCODE_DPAD_DOWN"); time.sleep(0.8)
shot("79-tv-abajo"); assert any("Actriz" in s for s in seen), f"No se llega a las carpetas: {seen}"
for _ in range(10):
    if focused().startswith("Acción"): break
    key("KEYCODE_DPAD_UP"); time.sleep(0.6)
key("KEYCODE_DPAD_CENTER"); find("Películas populares"); time.sleep(3); shot("79-tv-carpeta"); key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN"); time.sleep(1); print("foco carpeta", focused(), flush=True); shot("79-tv-carpeta-foco")
back(); find("Géneros"); time.sleep(1); print("foco al volver", focused(), flush=True)

# Con teclas, como el mando de una TV, y a tamaño de TV.
adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "320"); adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16); find("PELÍCULAS", 40); time.sleep(4)
shot("47-tv-fondo"); time.sleep(9); shot("48-tv-fondo-cambia")
key("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT"); time.sleep(2); shot("11-tv-rueda-series")
key("KEYCODE_DPAD_CENTER"); find("Tendencias"); time.sleep(3)
for _ in range(12):
    where = focused(); print("foco series", where, flush=True)
    if where.startswith("Cartelera"):
        shot("70-tv-cartelera"); key("KEYCODE_DPAD_RIGHT"); time.sleep(1.5); after = focused(); assert after.startswith("Cartelera") and after != where, f"La cartelera no cambia: {after}"
        shot("71-tv-cartelera2")
    if any(where.startswith(n) for n in ("La marea", "Doce", "El taxista", "Bruma", "Carta", "Segundo", "La casa", "Kil", "Noche")):
        break
    key("KEYCODE_DPAD_DOWN"); time.sleep(0.8)
shot("12-tv-series")
key("KEYCODE_DPAD_CENTER"); time.sleep(4); shot("13-tv-ficha")


def escapes(screen):
    """Llega a la flecha de volver con el mando y comprueba que se puede salir de ella."""
    for _ in range(12):
        if focused().startswith("Volver"):
            break
        key("KEYCODE_DPAD_UP"); time.sleep(0.6)
    where = focused(); assert where.startswith("Volver"), f"{screen}: no se llega a la flecha, sino a {where}"
    shot("69-flecha-" + screen)
    key("KEYCODE_DPAD_DOWN"); time.sleep(0.8); where = focused(); print("foco", screen, "abajo", where, flush=True)
    assert where != "nada" and not where.startswith("Volver"), f"{screen}: el mando se queda atrapado en la flecha"


key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN"); escapes("ficha")
key("KEYCODE_DPAD_UP"); time.sleep(0.8); assert focused().startswith("Volver"); key("KEYCODE_DPAD_CENTER"); find("Doce faros"); assert not any(t == "Guardar" for t, _, _ in nodes()), "La flecha no volvió"; back()
find("SERIES")
key("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT"); time.sleep(1); key("KEYCODE_DPAD_CENTER"); find("Universo Marvel", 40); find(" películas", 40); time.sleep(3)


def heights():
    return {t: c[1] for t, c, _ in nodes() if t and "película" not in t and "vistas" not in t}


# Al moverse de lado en la misma fila la lista no se debe mover (solo crece el póster enfocado).
key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN"); time.sleep(4); before = heights(); shot("45-tv-quieta-antes")
for _ in range(4):
    key("KEYCODE_DPAD_RIGHT"); time.sleep(1); now = heights()
    moved = [t for t in before if abs(now.get(t, -999) - before[t]) > 4]
    print("se movieron", moved, "de", len(before), flush=True)
    assert len(before) > 5 and len(moved) <= 2, "La lista salta al cambiar de póster"
shot("46-tv-quieta-despues")
key("KEYCODE_DPAD_CENTER"); find("en orden"); time.sleep(3); shot("31-tv-saga"); key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN"); escapes("saga"); back(); back(); find("SAGAS")
key("KEYCODE_DPAD_RIGHT", "KEYCODE_DPAD_RIGHT"); time.sleep(1); key("KEYCODE_DPAD_CENTER"); find("Estrenos: películas"); time.sleep(3)
key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_RIGHT"); time.sleep(1); shot("26-tv-listas"); back(); find("LISTAS"); key("KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_LEFT")
key("KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_LEFT", "KEYCODE_DPAD_LEFT"); time.sleep(2)
import datetime
if datetime.date.today().month in (12, 1):
    find("TU 20"); key("KEYCODE_DPAD_CENTER"); time.sleep(4); shot("75-ano-portada")
    for n in ("tiempo", "cuenta", "genero", "mas-visto", "cara", "boleto"):
        key("KEYCODE_DPAD_RIGHT"); time.sleep(3); shot("76-ano-" + n)
    back(); time.sleep(2); key("KEYCODE_DPAD_LEFT"); time.sleep(2)
find("AJUSTES"); shot("14-tv-rueda-ajustes")
key("KEYCODE_DPAD_CENTER"); find("Aspecto"); time.sleep(2); shot("15-tv-aspecto")
tap("Matiné"); time.sleep(2); shot("16-tv-matine")
tap("Debrid"); time.sleep(1); shot("17-tv-debrid")
# Fuera el TorBox de mentira: los pasos siguientes usan su cuadro de texto vacío.
adb("shell", "input", "swipe", "1300", "800", "1300", "400", "600"); time.sleep(1.5)
tap("Desconectar"); time.sleep(1)
for _ in range(2):
    adb("shell", "input", "swipe", "1300", "350", "1300", "900", "300"); time.sleep(1)
tap("Debrid"); time.sleep(1)


def keyboard_open():
    return "mInputShown=true" in adb("shell", "dumpsys", "input_method")


# Pasar por un cuadro de texto con las flechas no debe abrir el teclado; OK, sí.
adb("shell", "settings", "put", "secure", "show_ime_with_hard_keyboard", "1")
key("KEYCODE_DPAD_RIGHT")
for _ in range(12):
    assert not keyboard_open(), "El teclado se abrió solo al pasar por el cuadro"
    if any("Pulsa OK para escribir" in t for t, _, _ in nodes()):
        break
    key("KEYCODE_DPAD_DOWN", "KEYCODE_DPAD_RIGHT")
shot("54-tv-cuadro"); find("Pulsa OK para escribir", 5)
key("KEYCODE_DPAD_CENTER"); time.sleep(2); shot("55-tv-teclado"); assert keyboard_open(), "OK no abre el teclado"
adb("shell", "input", "text", "abc"); time.sleep(1); key("KEYCODE_BACK"); time.sleep(1); shot("56-tv-escrito"); assert not keyboard_open(), "Atrás no cierra el teclado"
key("KEYCODE_DPAD_DOWN"); time.sleep(1); shot("57-tv-tras-cuadro"); key("KEYCODE_DPAD_DOWN"); find("Pulsa OK para escribir", 8); shot("58-tv-otro-cuadro"); assert not keyboard_open(), "El teclado se reabrió al salir del cuadro"
adb("shell", "wm", "size", "reset"); adb("shell", "wm", "density", "reset"); time.sleep(3)
find("Debrid"); shot("18-debrid")
tap("Reproducción"); shot("19-idioma"); adb("shell", "input", "swipe", "500", "1900", "500", "700", "500"); time.sleep(1.5); shot("53-ajustes-subs"); adb("shell", "input", "swipe", "500", "700", "500", "2100", "300"); time.sleep(1.5); adb("shell", "input", "swipe", "500", "700", "500", "2100", "300"); time.sleep(1.5); tap("English"); time.sleep(4); find("Language"); shot("20-ingles")
while not any(t == "Exit" for t, _, _ in nodes()):
    back()
    assert PKG in adb("shell", "dumpsys", "activity", "activities").split("ResumedActivity")[1][:200], "No encontró el botón de salir"
tap("Exit")
assert PKG not in adb("shell", "dumpsys", "activity", "activities").split("ResumedActivity")[1][:200], "El botón de salir no cierra la app"

# Con la app recién instalada: vuelve al español y sin fuentes.
adb("shell", "pm", "clear", PKG)
# Los servicios de verdad solo se tocan a mano: pueden estar caídos.
FULL_NET = False
# Explorar fuentes: buscadores conocidos y directorio de la comunidad.
def scroll_to(text, n=12):
    for _ in range(n):
        hit = [c for t, c, _ in nodes() if text in t and 300 < c[1] < 2050]
        if hit: return hit[0]
        adb("shell", "input", "swipe", "500", "1700", "500", "1000", "500"); time.sleep(1.5)
    shot("fallo"); sys.exit(f"No se llega a «{text}»")


def press_near(name, button):
    x, y = scroll_to(name); y0 = y
    hits = sorted(c[1] for t, c, _ in nodes() if t == button and c[1] > y0)
    if not hits:
        adb("shell", "input", "swipe", "500", "1500", "500", "1100", "500"); time.sleep(1.5); y0 = scroll_to(name)[1]
        hits = sorted(c[1] for t, c, _ in nodes() if t == button and c[1] > y0)
    bx = next(c[0] for t, c, _ in nodes() if t == button and c[1] == hits[0])
    adb("shell", "input", "tap", str(bx), str(hits[0])); time.sleep(3)


def open_sources():
    adb("shell", "am", "force-stop", PKG); adb("shell", "am", "start", "-W", "-n", f"{PKG}/.MainActivity"); time.sleep(16); find("PELÍCULAS", 40); time.sleep(2)
    for _ in range(14):
        if any(t == "FUENTES" and abs(c[0] - WIDE // 2) < 260 for t, c, _ in nodes()): break
        key("KEYCODE_DPAD_LEFT"); time.sleep(1)
    key("KEYCODE_DPAD_CENTER"); find("Explorar fuentes"); time.sleep(1)


WIDE = 1080
open_sources(); shot("80-fuentes"); tap("Explorar fuentes"); find("Para encontrar"); time.sleep(3); shot("81-explorar")
assert any(t == "Torrentio" for t, _, _ in nodes()), "Falta Torrentio"
if FULL_NET:
    press_near("Torrentio", "Añadir"); time.sleep(12); shot("82-torrentio-real"); print("real", [t for t, _, _ in nodes() if t][:22], flush=True)
    press_near("Comet", "Añadir"); time.sleep(12); shot("82-comet-real"); print("real", [t for t, _, _ in nodes() if t][:22], flush=True)
scroll_to("Todas"); shot("83-comunidad")
press_near("Addon de prueba", "Añadir"); find("Añadida"); shot("84-anadida")
scroll_to("Cine latino"); names = [t for t, _, _ in nodes()]; assert "Vídeos NSFW" not in names and names.count("Addon de prueba") <= 1, names
press_near("Listas caídas", "Añadir"); time.sleep(3); shot("85-caida")
scroll_to("Pide configurar"); shot("86-pide")
for _ in range(8): adb("shell", "input", "swipe", "500", "900", "500", "1900", "250")
time.sleep(1.5); adb("shell", "input", "tap", *map(str, next(c for _, c, e in nodes() if e))); time.sleep(1); adb("shell", "input", "text", "subtitulos"); time.sleep(2); shot("87-buscar")
found = [t for t, _, _ in nodes()]; assert "Subtítulos en español" in found and "Torrentio" not in found, found
key("KEYCODE_BACK"); back(); find("Explorar fuentes"); back()
adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW", "-d", "stremio://torrentsdb.com/manifest.json", "-p", PKG); find("¿Añadir esta fuente?"); shot("88-enlace")
if FULL_NET:
    tap("Añadir"); time.sleep(10); shot("89-enlace-real"); print("real", [t for t, _, _ in nodes() if t][:12], flush=True)
back()
adb("shell", "pm", "clear", PKG)
# Tele
adb("shell", "wm", "size", "1920x1080"); adb("shell", "wm", "density", "320"); adb("shell", "settings", "put", "system", "accelerometer_rotation", "0"); WIDE = 1920
open_sources(); shot("90-tv-fuentes")
for _ in range(4):
    if focused().startswith("Explorar"): break
    key("KEYCODE_DPAD_DOWN")
key("KEYCODE_DPAD_CENTER"); find("Para encontrar"); time.sleep(3); shot("91-tv-explorar")
for _ in range(6):
    if focused().startswith("Añad"): break
    key("KEYCODE_DPAD_DOWN")
key("KEYCODE_DPAD_CENTER"); time.sleep(10); print("foco tras añadir", focused(), flush=True); shot("91-tv-anadir"); assert focused().startswith("Añad"), "Se pierde la selección al añadir"
seen = []
for n in range(12):
    key("KEYCODE_DPAD_DOWN"); time.sleep(0.6); seen.append(focused()); print("foco explorar", seen[-1], flush=True)
    if n in (2, 5): shot(f"92-tv-foco-{n}")
shot("93-tv-abajo"); assert any(s.startswith("Todas") for s in seen) and any(s.startswith("Añadir") for s in seen), f"El foco no baja: {seen}"
back(); find("Explorar fuentes"); print("foco al volver", focused(), flush=True)
back()
adb("shell", "wm", "size", "reset"); adb("shell", "wm", "density", "reset"); time.sleep(2)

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
