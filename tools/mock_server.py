"""TMDb y addon simulados para la prueba en emulador. No contiene datos reales."""
import hashlib
import io
import json
import os
import re
import socket
import threading
import time
import subprocess
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from PIL import Image, ImageDraw

PORT = 8099
VIDEO = "/tmp/cinepr-video"
NAMES = ["La marea alta", "Doce faros", "El taxista de Ponce", "Bruma", "Carta desde Vieques", "Segundo turno",
         "La casa del mangle", "Kilómetro 31", "Noche de San Juan", "El último guaraguao", "Vientos alisios", "Cañaveral"]


def item(i, kind):
    name = NAMES[i % len(NAMES)] + ("" if i < len(NAMES) else f" {i // len(NAMES) + 1}")
    d = {"id": 100 + i, "poster_path": f"/p{i}.jpg", "backdrop_path": f"/b{i}.jpg", "vote_average": 5.5 + (i * 7 % 40) / 10,
         "overview": "Cuando el faro se apaga, una familia tiene una sola noche para encontrar a quien lo cuidaba.", "media_type": kind}
    d.update({"title": name, "release_date": f"{1990 + i}-05-01"} if kind == "movie" else {"name": name, "first_air_date": f"{2000 + i % 25}-05-01"})
    return d


# Páginas de un cine con la misma forma que las de verdad: slug, nombre, género, días hasta el estreno y si TMDb la tiene.
CINE = [("la-marea-alta", "La marea alta", "Drama", -9, True), ("robots-de-playa", "Robots de playa &amp; sol", "Animation", -2, False),
        ("entre-estrellas", "Entre estrellas", "Science Fiction", 1, True), ("la-esquina", "La esquina &#39;tá en vela", "Comedy", 6, False),
        ("el-faro-2", "El faro 2", "Horror", 6, True), ("sin-fecha", "Sin fecha todavía", "", None, False)]


def day(n, f="%Y-%m-%d"):
    return time.strftime(f, time.gmtime(time.time() + 86400 * n))


def cinema(path):
    base = f"http://10.0.2.2:{PORT}/cine/"
    if path == "showtimes/":
        rows = "".join(f"<h5>{n}</h5><ul>" + "".join(f'<li><a href="{base}checkout/showing/{s}/{k}/">{h}</a></li>' for k, h in enumerate(["3:00 pm", "5:25 pm", "7:40 pm", "8:50 pm"], 1)) + "</ul>" for s, n, *_ in CINE[:2])
        soon = " - ".join(f'<a href="{base}movie/{s}/">{n}</a>' for s, n, *_ in CINE[1:])
        return f"<h1>Showtimes</h1><h2>Showtimes</h2><h3>Prueba</h3><h4>{day(1, '%A, %B %-d, %Y')}</h4>{rows}<h2>COMING SOON</h2><p>COMING SOON\n{soon}</p><h2>Footer</h2>"
    s, n, g, d, _ = next(c for c in CINE if f"/{c[0]}/" in path)
    date = "" if d is None else f'<span itemprop="dateCreated">{day(d)}</span>'
    return f'<h1 itemprop="name">{n}</h1><span itemprop="description">Una noche, un pueblo y un secreto que nadie quiere contar.</span><span itemprop="genre">{g}</span><span itemprop="duration">PT1H46M</span><span itemprop="contentRating">PG-13</span>{date}<div itemprop="actor" itemscope itemtype="x"><span itemprop="name">Actriz de prueba</span></div><a itemprop="image" href="http://10.0.2.2:{PORT}/img/w342/p{s}.jpg?fit=crop&w=1000">x</a>'


def tmdb(path, q):
    if path == "/search/movie":
        for k, c in enumerate(CINE):
            if c[4] and c[1] == q["query"][0]:
                return {"results": [dict(item(3, "movie"), original_title=c[1], release_date="1999-01-01"), dict(item(k + 8, "movie"), title=c[1], release_date=day(c[3]))]}
    if m := re.fullmatch(r"/tv/(\d+)/season/(\d+)", path):
        return {"episodes": [{"episode_number": n, "name": f"Capítulo {n}", "still_path": f"/s{n}.jpg", "air_date": f"2024-02-{n:02}", "runtime": 48} for n in range(1, 9)]}
    if m := re.fullmatch(r"/(movie|tv)/(\d+)", path):
        kind, i = m[1], int(m[2]) - 100
        d = item(i, kind)
        d.update({
            "tagline": "Alguien tiene que quedarse", "runtime": 118 if kind == "movie" else None,
            "genres": [{"id": 1, "name": "Drama"}, {"id": 2, "name": "Misterio"}], "original_title": "High Tide",
            "belongs_to_collection": {"id": 44, "name": "La marea - Colección"} if kind == "movie" else None,
            "videos": {"results": [{"key": "abc", "site": "YouTube", "type": "Trailer", "iso_639_1": "es"}]},
            "external_ids": {"imdb_id": "tt0000100"},
            "credits": {"cast": [{"id": 500 + n, "name": f"Actor {n}", "character": f"Papel {n}", "profile_path": f"/c{n}.jpg"} for n in range(8)]},
            "recommendations": {"results": [item(n, kind) for n in range(6)]},
        })
        if kind == "tv":
            d["next_episode_to_air"] = {"episode_number": 4, "season_number": 3, "air_date": time.strftime("%Y-%m-%d", time.gmtime(time.time() + 86400 * 3))}
            d["seasons"] = [{"season_number": n, "episode_count": 8} for n in range(0, 4)]
        return d
    if m := re.fullmatch(r"/(movie|tv)/(\d+)/images", path):
        # Uno sin logo, para ver también el nombre escrito.
        return {"logos": [] if int(m[2]) % 3 == 2 else [{"file_path": "/logo0.svg", "iso_639_1": "es"}, {"file_path": f"/logo{m[2]}.png", "iso_639_1": "es"}]}
    if path.startswith("/genre/"):
        return {"genres": [{"id": n, "name": g} for n, g in enumerate(["Acción", "Comedia", "Drama", "Misterio", "Terror"], 1)]}
    if m := re.fullmatch(r"/find/tt(\d+)", path):
        n = int(m[1]) % 100
        return {"movie_results": [item(n, "movie")], "tv_results": [item(n, "tv")]}
    if path.endswith("/external_ids"):
        return {"imdb_id": None}
    if path.startswith("/person/"):
        return {"id": 500, "name": "Actor 0", "biography": "Nacida en Mayagüez, empezó en el teatro.", "profile_path": "/c0.jpg",
                "combined_credits": {"crew": [dict(item(n, "movie"), job="Director") for n in range(3, 7)], "cast": [item(n, "tv" if n % 3 == 0 else "movie") for n in range(9)]}}
    if path == "/search/person":
        return {"results": [{"id": 500, "name": q["query"][0]}]}
    if path == "/search/collection":
        name = q["query"][0]
        return {"results": [{"id": sum(map(ord, name)) % 9000 + 1, "name": name, "poster_path": f"/p{len(name)}.jpg", "backdrop_path": f"/b{len(name)}.jpg"}]}
    if m := re.fullmatch(r"/collection/(\d+)", path):
        n = int(m[1])
        parts = [item(n % 12 + k, "movie") for k in range(6)]
        parts[5]["release_date"] = ""
        return {"id": n, "name": f"Saga {n} - Colección", "overview": "Seis noches, un mismo faro.", "poster_path": f"/p{n % 30}.jpg", "backdrop_path": f"/b{n % 30}.jpg", "parts": parts[::-1]}
    if path == "/configuration":
        return {"images": {}}
    kind = "tv" if "/tv" in path else "movie"
    page = int(q.get("page", ["1"])[0])
    return {"page": page, "total_pages": 3, "results": [item((page - 1) * 20 + n, kind) for n in range(20)]}


def picture(name):
    if name.startswith("/logo") or name.startswith("logo"):
        im = Image.new("RGBA", (500, 160), (0, 0, 0, 0)); d = ImageDraw.Draw(im); d.rounded_rectangle([4, 30, 496, 130], 24, outline="white", width=8); d.text((60, 48), "LOGO", fill="white", font_size=64)
        out = io.BytesIO(); im.save(out, "PNG"); return out.getvalue()
    h = hashlib.md5(name.encode()).digest()
    w, ht = (780, 440) if name[1] in "bs" else (342, 513)
    im = Image.new("RGB", (w, ht), tuple(60 + b % 120 for b in h[:3]))
    d = ImageDraw.Draw(im)
    for k in range(6):
        x, y, r = h[k] * w // 255, h[k + 6] * ht // 255, 40 + h[k + 3] % 130
        d.ellipse([x - r, y - r, x + r, y + r], fill=tuple(90 + b % 160 for b in h[k:k + 3]))
    out = io.BytesIO()
    im.save(out, "JPEG")
    return out.getvalue()


TORRENT = {}
CATALOGS = [{"type": t, "id": i, "name": n, "extra": [{"name": "skip"}]} for t, i, n in [
    ("movie", "latest", "Latest Movies"), ("series", "today", "Top 25 Series"), ("movie", "faros", "Cine de faros")]]
CATALOGS.append({"type": "movie", "id": "buscar", "name": "Buscar", "extra": [{"name": "search", "isRequired": True}]})


def catalog(path):
    m = re.search(r"skip=(\d+)", path)
    skip = int(m[1]) if m else 0
    return {"metas": [{"id": f"tt{9000 + n}", "type": "movie", "name": NAMES[n % len(NAMES)], "releaseInfo": "2026", "imdbRating": "7.4",
                       "poster": f"http://10.0.2.2:{PORT}/img/w342/l{n}.jpg"} for n in range(skip, min(skip + 20, 45))]}


def streams():
    host = f"http://10.0.2.2:{PORT}"
    out = [{"name": "Prueba\n1080p", "title": "La.marea.alta.1080p.ROTO.Latino\n💾 1.5 GB", "url": f"{host}/video/no-existe.m3u8"},
           {"name": "Prueba\n1080p", "title": "La.marea.alta.1080p.HLS\n💾 1.4 GB", "url": f"{host}/video/v.m3u8"}]
    for q, s, g in [("2160p", 34, "18.2"), ("1080p", 210, "4.1"), ("720p", 88, "1.9"), ("480p", 5, "0.7")]:
        out.append({"name": f"Prueba\n{q}", "title": f"La.marea.alta.{q}.x265.Dual\n👤 {s} 💾 {g} GB ⚙️ Demo", "infoHash": hashlib.sha1(q.encode()).hexdigest(), "fileIdx": 0})
    if TORRENT:
        out.append({"name": "Prueba\n720p", "title": "La.marea.alta.720p.COMPARTIDO\n👤 40 💾 0.02 GB", "infoHash": TORRENT["hash"], "sources": [f"tracker:{host}/announce"]})
    return {"streams": out}


def collections():
    """Colecciones inventadas con la forma de las que exporta Nuvio."""
    img = f"http://10.0.2.2:{PORT}/img/"
    def folder(title, sources, shape="LANDSCAPE", cover=True, hide=False):
        return {"id": title, "title": title, "tileShape": shape, "hideTitle": hide, "coverImageUrl": f"{img}b{len(title)}.jpg" if cover else f"http://10.0.2.2:{PORT}/nada.jpg", "sources": sources, "catalogSources": []}
    def discover(title, media="MOVIE", **filters):
        return {"title": title, "sortBy": "popularity.desc", "tmdbId": None, "filters": filters, "provider": "tmdb", "mediaType": media, "tmdbSourceType": "DISCOVER"}
    def tmdb(title, kind, n, media="MOVIE"):
        return {"title": title, "sortBy": "original", "tmdbId": n, "filters": {}, "provider": "tmdb", "mediaType": media, "tmdbSourceType": kind}
    addon = lambda c, t="movie": {"type": t, "genre": "", "addonId": "x", "provider": "addon", "catalogId": c}
    return [
        {"id": "1", "title": "Genres", "folders": [folder("Action", [discover("Popular Movies", withGenres="28"), discover("New Series", "TV", withGenres="10759")]), folder("Comedy", [discover("Popular Movies")], cover=False), folder("Sci-Fi", [discover("Popular Movies")], hide=True)]},
        {"id": "2", "title": "Streaming Services", "folders": [folder("Servicio Uno", [addon("nfx"), addon("nfx", "series")]), folder("Perdido", [addon("mdblist.1")])]},
        {"id": "3", "title": "Actors", "folders": [folder(f"Actriz {n}", [tmdb("Popular Movies", "PERSON", 500), tmdb("Popular Series", "PERSON", 500, "TV")], "POSTER") for n in range(30)]},
        {"id": "4", "title": "Legendary Directors", "folders": [folder("Directora Rosa", [addon("mdblist.2")], "POSTER")]},
        {"id": "5", "title": "Awards", "folders": [folder("Academy Awards", [{"title": "x", "provider": "trakt", "mediaType": "MOVIE", "traktListId": 5}])]},
    ]


def scoreboard(league):
    """Marcadores inventados con la forma de los de ESPN."""
    def event(n, state, detail, home, away, hs, as_, tv, start):
        def side(where, name, score, color):
            return {"homeAway": where, "score": str(score), "team": {"displayName": f"Ciudad {name}", "shortDisplayName": name, "color": color, "logo": f"http://10.0.2.2:{PORT}/img/p{name}.jpg"}}
        return {"id": f"{league}{n}", "date": time.strftime("%Y-%m-%dT%H:%MZ", time.gmtime(time.time() + start)), "name": f"{away} at {home}",
                "status": {"type": {"state": state, "shortDetail": detail}},
                "competitions": [{"competitors": [side("home", home, hs, "0c5c8a"), side("away", away, as_, "8a1c2c")], "broadcasts": [{"market": "national", "names": [tv]}], "geoBroadcasts": []}]}
    boards = {
        "nba": [event(1, "in", "3:55 - 4th", "Faros", "Coquíes", 85, 106, "ESPN2", -7200), event(2, "in", "Halftime", "Gallos", "Cangrejos", 51, 48, "NBA TV", -3600), event(3, "pre", "", "Vaqueros", "Piratas", 0, 0, "Canal raro", 7200), event(4, "post", "Final", "Leones", "Mets", 99, 101, "ESPN", -40000)],
        "nhl": [event(5, "in", "Bot 7th", "Osos", "Reyes", 3, 0, "TNT", -5000)],
        "eng.1": [event(6, "post", "FT", "Mareas", "Palmas", 2, 1, "USA Net", -50000)],
        "ufc": [{"id": "u1", "date": time.strftime("%Y-%m-%dT%H:%MZ", time.gmtime(time.time() + 90000)), "name": "Velada 12: Rosa vs. Colón", "status": {"type": {"state": "pre"}}, "competitions": [{"competitors": [{"athlete": {"displayName": "Rosa"}}]}]}],
    }
    return {"events": boards.get(league, [])}


LIVE = [("USA | Deportes", "US: ESPN 2 HD"), ("USA | Deportes", "US: ESPN 2 SD"), ("USA | Deportes", "US: ESPN FHD"), ("NBA", "NBA 01: Osos vs Reyes"), ("USA", "NBA TV HD"),
        ("USA", "HBO"), ("USA", "CNN"), ("USA", "TNT HD"), ("Infantil", "Dibujos 24/7"), ("Fútbol", "Gol TV"), ("PPV", "UFC PPV 1"), ("Noticias", "Noticentro")]


HITS = []


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        u = urlparse(self.path)
        if u.path.startswith("/3/"):
            return self.reply(json.dumps(tmdb(u.path[2:], parse_qs(u.query))).encode(), "application/json")
        if u.path.startswith("/cine/"):
            return self.reply(cinema(u.path[6:]).encode(), "text/html; charset=utf-8")
        if u.path.startswith("/sports/"):
            return self.reply(json.dumps(scoreboard(u.path.split("/")[-2])).encode(), "application/json")
        if u.path == "/player_api.php":
            q = parse_qs(u.query)
            action = q.get("action", [""])[0]
            print("xtream", action, flush=True)
            if q.get("password") != ["buena"]:
                return self.reply(b'{"user_info":{"auth":0}}', "application/json")
            groups = sorted({g for g, _ in LIVE})
            out = {"": {"user_info": {"auth": 1, "status": "Active", "allowed_output_formats": ["m3u8", "ts"]}, "server_info": {}},
                   "get_live_categories": [{"category_id": str(n), "category_name": g, "parent_id": 0} for n, g in enumerate(groups)],
                   "get_live_streams": [{"num": n, "name": c, "stream_id": n + 1, "stream_icon": None, "category_id": str(groups.index(g))} for n, (g, c) in enumerate(LIVE)]}[action]
            return self.reply(json.dumps(out).encode(), "application/json")
        if u.path == "/pedidos":
            return self.reply(json.dumps(HITS).encode(), "application/json")
        if u.path in ("/directorio.json", "/net.json"):
            def entry(path, name, **m):
                return {"transportUrl": f"http://10.0.2.2:{PORT}{path}/manifest.json", "transportName": "http",
                        "manifest": {"id": name, "version": "1.0.0", "name": name, "description": f"{name}: descripción inventada para la prueba.", "types": ["movie", "series"], "resources": ["catalog"], "catalogs": CATALOGS, **m}}
            out = [entry("/addon", "Addon de prueba"), entry("/caido", "Listas caídas"), entry("/subs", "Subtítulos en español", resources=["subtitles"], catalogs=[]),
                   entry("/pide", "Pide configurar", catalogs=[], behaviorHints={"configurable": True, "configurationRequired": True})]
            if u.path == "/net.json":
                # El otro directorio: repite uno, trae uno nuevo y uno que no debe salir.
                out = {"addons": [entry("/addon", "Addon de prueba"), entry("/addon/latino", "Cine latino"), entry("/x", "Vídeos NSFW")]}
            return self.reply(json.dumps(out).encode(), "application/json")
        if u.path == "/pide/clave/manifest.json":
            return self.reply(json.dumps({"id": "pide", "version": "1", "name": "Ya configurada", "types": ["movie"], "resources": ["catalog"], "catalogs": CATALOGS}).encode(), "application/json")
        if u.path == "/kaptain.json":
            return self.reply(json.dumps(collections()).encode(), "application/json")
        if u.path == "/lista.m3u":
            # Como las de verdad: miles de películas y series, y los canales por medio.
            out = ["#EXTM3U"]
            for n in range(4000):
                out += [f'#EXTINF:-1 tvg-logo="" group-title="Películas",Película deportiva {n} (2019)', f"http://10.0.2.2:{PORT}/movie/a/b/{n}.mkv"]
                out += [f'#EXTINF:-1 group-title="Series",Serie {n} S01 E02', f"http://10.0.2.2:{PORT}/series/a/b/{n}.mp4"]
            for n, (g, c) in enumerate(LIVE):
                out += [f'#EXTINF:-1 tvg-id="" group-title="{g}",{c}', f"http://10.0.2.2:{PORT}/live/a/b/{n}.m3u8"]
            return self.reply("\n".join(out).encode(), "audio/x-mpegurl")
        if u.path.startswith("/live/"):
            # Todos los canales dan el mismo vídeo; el de «ESPN 2 SD» de la cuenta está caído, para ver el salto al siguiente.
            name = u.path.rsplit("/", 1)[1]
            print("canal", name, flush=True)
            HITS.append(name)
            if name.endswith(".ts"):
                return self.stream() if name != "2.ts" else self.send_error(404)
            if name == "10.m3u8":
                # Un canal que da un solo trozo y se queda mudo: la app tiene que pasar al otro formato.
                first = f"http://10.0.2.2:{PORT}/video/v0.ts"
                return self.reply(f"#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:0\n#EXTINF:4.0,\n{first}\n".encode(), "application/vnd.apple.mpegurl")
            if u.path != "/live/prueba/buena/2.m3u8":
                return self.reply(re.sub(r"(?m)^(v\d+\.ts)$", rf"http://10.0.2.2:{PORT}/video/\1", open(f"{VIDEO}/v.m3u8").read()).encode(), "application/vnd.apple.mpegurl")
        if u.path.startswith("/img/"):
            return self.reply(picture("/" + u.path.rsplit("/", 1)[1]), "image/jpeg")
        if u.path.startswith("/torbox/"):
            # Cuenta de mentira: valida la clave, pero no sabe abrir torrents. Si uno se ve, lo bajó la app.
            data = {"email": "prueba@ejemplo.com", "plan": 3, "premium_expires_at": "2099-01-01T00:00:00Z"} if u.path.endswith("/user/me") else []
            return self.reply(json.dumps({"success": True, "data": data}).encode(), "application/json")
        if u.path == "/announce":
            # Rastreador mínimo: siempre responde que lo comparte este equipo.
            return self.reply(b"d8:intervali60e5:peers6:" + bytes([10, 0, 2, 2]) + (6882).to_bytes(2, "big") + b"e", "text/plain")
        if u.path == "/addon/manifest.json":
            m = {"id": "pr.prueba", "name": "Addon de prueba", "version": "1.0.0", "description": "Resultados inventados para la prueba automática.",
                 "resources": ["stream", "catalog", "subtitles"], "catalogs": CATALOGS, "types": ["movie", "series"], "idPrefixes": ["tt"]}
            return self.reply(json.dumps(m).encode(), "application/json")
        if u.path.startswith("/addon/catalog/"):
            return self.reply(json.dumps(catalog(u.path)).encode(), "application/json")
        if u.path.startswith("/addon/subtitles/"):
            return self.reply(json.dumps({"subtitles": [{"id": "1", "lang": "spa", "url": f"http://10.0.2.2:{PORT}/sub.srt"}]}).encode(), "application/json")
        if u.path == "/sub.srt":
            text = "\n\n".join(f"{n + 1}\n00:00:{n * 5:02},000 --> 00:00:{n * 5 + 4:02},900\nSubtítulo de prueba {n + 1}" for n in range(11))
            return self.reply(text.encode(), "text/plain")
        if u.path.startswith("/addon/stream/"):
            return self.reply(json.dumps(streams()).encode(), "application/json")
        if u.path.startswith("/video/"):
            f = os.path.join(VIDEO, os.path.basename(u.path))
            if os.path.exists(f):
                return self.reply(open(f, "rb").read(), "application/vnd.apple.mpegurl" if f.endswith("m3u8") else "video/mp2t")
        self.send_error(404)

    def stream(self):
        # Como un servidor de canales: un poco de golpe y el resto a la velocidad a la que se ve.
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.end_headers()
        parts = sorted((f for f in os.listdir(VIDEO) if re.fullmatch(r"v\d+\.ts", f)), key=lambda f: int(f[1:-3]))
        try:
            for n, f in enumerate(parts):
                self.wfile.write(open(f"{VIDEO}/{f}", "rb").read())
                if n > 1:
                    time.sleep(4)
        except OSError:
            pass

    def reply(self, body, kind):
        self.send_response(200)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, *a):
        pass


os.makedirs(VIDEO, exist_ok=True)
subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "testsrc2=s=640x360:r=24:d=60", "-f", "lavfi", "-i", "sine=d=60",
                "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", "-c:a", "aac", "-hls_time", "4", "-hls_list_size", "0", f"{VIDEO}/v.m3u8"], check=True)


def share():
    """Comparte de verdad un vídeo por BitTorrent, para probar los torrents sin servicio debrid."""
    import libtorrent as lt
    folder = "/tmp/compartido"
    os.makedirs(folder, exist_ok=True)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", f"{VIDEO}/v.m3u8", "-c", "copy", "-bsf:a", "aac_adtstoasc", f"{folder}/La.marea.alta.720p.mp4"], check=True)
    fs = lt.file_storage()
    lt.add_files(fs, f"{folder}/La.marea.alta.720p.mp4")
    t = lt.create_torrent(fs, 256 * 1024)
    lt.set_piece_hashes(t, folder)
    info = lt.torrent_info(lt.bdecode(lt.bencode(t.generate())))
    session = lt.session({"listen_interfaces": "0.0.0.0:6881", "enable_dht": False, "allow_multiple_connections_per_ip": True})
    handle = session.add_torrent({"ti": info, "save_path": folder})
    TORRENT.update(hash=str(info.info_hash()), session=session, handle=handle)
    print("compartiendo", TORRENT["hash"], os.path.getsize(f"{folder}/La.marea.alta.720p.mp4"), flush=True)


def flaky():
    """Puerta lenta al que comparte; la primera conexión se queda muda a los 3 MB, como pasa en redes reales."""
    door = socket.create_server(("0.0.0.0", 6882))
    count = 0

    def pump(a, b, limit, rate):
        total = 0
        try:
            while data := a.recv(16384):
                total += len(data)
                if limit and total > limit:
                    print("conexión muda", flush=True)
                    time.sleep(3600)
                if rate:
                    time.sleep(len(data) / rate)
                b.sendall(data)
        except OSError:
            pass
        a.close(); b.close()

    while True:
        client, _ = door.accept()
        count += 1
        print("conexión", count, flush=True)
        seed = socket.create_connection(("127.0.0.1", 6881))
        threading.Thread(target=pump, args=(seed, client, 3_000_000 if count == 1 else 0, 1_500_000), daemon=True).start()
        threading.Thread(target=pump, args=(client, seed, 0, 0), daemon=True).start()


try:
    share()
    threading.Thread(target=flaky, daemon=True).start()
except ImportError:
    print("sin libtorrent: no se comparte nada", flush=True)
ThreadingHTTPServer(("0.0.0.0", PORT), Handler).serve_forever()
