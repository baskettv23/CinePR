# CinePR

App Android para explorar series y películas, buscar fuentes con addons y plugins propios, y reproducirlas en móvil, tablet y Google TV. Hecha con Kotlin y Jetpack Compose.

CinePR es un reproductor. No aloja contenido, no trae fuentes instaladas y no recomienda ninguna. Lee la sección [Aspectos legales](#aspectos-legales-que-debes-revisar) antes de distribuirla.

## Instalar

Descarga `CinePR.apk` desde [Releases](https://github.com/baskettv23/CinePR/releases/latest) y ábrela en el equipo. Necesita Android 7.0 o superior. En Google TV puedes usar la app Downloader con este enlace:

```
https://github.com/baskettv23/CinePR/releases/latest/download/CinePR.apk
```

## Claves de API

| Servicio | Para qué | Dónde se pide | ¿Obligatoria? |
|---|---|---|---|
| TMDb | Catálogos, pósters, fichas, temporadas y episodios | <https://www.themoviedb.org/settings/api> | Sí |
| OMDb | Notas de IMDb, Rotten Tomatoes y Metacritic | <https://www.omdbapi.com/apikey.aspx> | No |
| Real-Debrid | Convertir magnets en vídeo | <https://real-debrid.com/apitoken>, o con código desde la app | No |
| TorBox | Convertir magnets en vídeo | Settings en <https://torbox.app> | No |

Hay dos formas de poner las de TMDb y OMDb:

1. **Dentro de la app** (Ajustes, Claves). Es la recomendada si vas a compartir la APK. Se guardan cifradas en el equipo.
2. **Al compilar**, con un archivo local que git ignora:

   ```bash
   cp secrets.properties.example secrets.properties
   # edita secrets.properties y pon tus claves
   ```

   Estas claves quedan dentro de la APK y cualquiera que la tenga puede extraerlas. Úsalo solo para tus propios equipos.

Los tokens de Real-Debrid y TorBox se escriben siempre en la app y nunca forman parte del código.

## Compilar

Necesitas JDK 17 o superior y el SDK de Android 35 (Android Studio los instala).

```bash
git clone https://github.com/baskettv23/CinePR.git
cd CinePR
./gradlew testDebugUnitTest        # pruebas
./gradlew :app:assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

En Windows usa `gradlew.bat`. Desde Android Studio basta con abrir la carpeta y pulsar Run.

## Uso

- **La rueda**: el menú principal. Arrastra con el dedo, o usa izquierda, derecha y OK en el mando.
- **Entrada animada**: video de apertura propio de 12 segundos con música de orquesta original (instrumentos de [FluidR3 GM](https://packages.debian.org/fluid-soundfont-gm), licencia MIT). Se salta con cualquier botón y se apaga en Ajustes > Aspecto.
- **Entradas de temporada**: en Navidad (1 dic a 14 ene), Año Nuevo (31 dic y 1 ene), Reyes (5 a 7 ene) y Halloween (24 a 31 oct) la entrada cambia sola.
- **Tu año en cine**: en diciembre y enero (y siempre desde Mi lista), un resumen con las horas, los géneros, lo más visto y un boleto para compartir. Se calcula en el equipo con lo reproducido en CinePR.
- **Cartelera**: lo que viene y las tandas de **Caribbean Cinemas Barceloneta**, leído de las páginas públicas del cine (como mucho cada 3 horas, y con «Actualizar»). Si TMDb tiene la película, se abre su ficha para guardarla o ver el tráiler; tocar una hora abre la web del cine para comprar. Para otro cine de la cadena, compila con `-PcinemaUrl=https://home.caribbeancinemas.com/<cine>/`.
- **Deportes**: marcadores en vivo, próximos y resultados (NBA, NFL, MLB, NHL, fútbol, UFC, F1 y universitarios) y los canales de **tu** lista. Pon un enlace M3U o servidor, usuario y clave (Xtream): CinePR descarta películas, series y canales que no sean de deportes, separa el resto por deporte y busca cuál da cada partido. La criba y la búsqueda van por palabras del nombre y del grupo, así que pueden fallar. No trae ninguna lista. Se guarda cifrada en el equipo y se renueva cada día. Los canales arrancan con unos segundos guardados; si se cortan, la reserva sube, se reconecta solo y, si sigue pasando, prueba el otro formato del canal (`.ts` o `.m3u8`) y después otro canal que dé lo mismo. Con cuentas de una sola conexión no hay vista previa.
- **Colecciones**: carpetas de actores, estudios, géneros, sagas, décadas y más, importadas de un JSON de Nuvio por enlace, por archivo o con el botón que baja las de Kaptain de su GitHub público. Se leen las fuentes de TMDb; streaming y directores, que en Nuvio dependen de addons, se resuelven también con TMDb. Lo que solo existe en otros addons o en Trakt se salta y se dice cuánto es.
- **Pausa de cine**: a los 8 segundos en pausa, el póster, el reparto y la hora a la que terminaría. A los 10 minutos deja que la pantalla se apague.
- **Función de cine**: antes de cada película se abre el telón y sale su título, mientras el vídeo se carga detrás. No sale al reanudar.
- **Fichas con vida**: cada ficha toma los colores de su póster y la imagen se mueve despacio con polvo de luz.
- **Cartelera**: en Películas y Series, un cartel ancho va pasando los estrenos con su logo (de TMDb).
- **Protector de pantalla**: tras 3 minutos sin tocar nada, escenas de tendencias con la hora. No mantiene la TV encendida.
- **Tema Puerto Rico**: colores de la bandera e ilustraciones propias del Viejo San Juan, El Yunque, la playa y la bahía bioluminiscente.
- **Porque viste…**: en Películas y Series, recomendaciones de TMDb a partir de lo último que se vio.
- **Apagado automático**: en el reproductor, por tiempo o al terminar el episodio. Detiene el vídeo; apagar la TV depende de su propio ajuste.
- **Torrents sin servicio**: apagado de fábrica. Este equipo baja el torrent mientras lo ves (con [libtorrent4j](https://github.com/aldenml/libtorrent4j), licencia MIT) y lo borra al terminar. Se usa si no hay ningún servicio conectado o si se elige «Torrents directos» en Ajustes > Debrid > «Usar primero». **Tu IP queda visible para quienes comparten ese torrent y tú también compartes mientras lo ves**: úsalo solo con contenido que tengas derecho a descargar.
- **Continuar**: el primer boleto del menú es lo último que dejaste a medias, o el episodio que toca. Con un clic busca el mejor enlace y lo pone por donde ibas. Se quita desde la ficha.
- **Fondo**: imágenes de tendencias que cambian cada 8 segundos. Se apaga en Ajustes, «Aspecto». **Salir** cierra la app.
- **Películas y Series**: tendencias, populares, mejor valoradas y estrenos, con filtro por género.
- **Sagas**: más de 150 sagas con todas sus películas por orden de estreno, y buscador para cualquier otra. La lista de películas la mantiene TMDb, así que las nuevas entregas aparecen solas. Desde la ficha de una película se salta a su saga. Cuenta las que ya viste y te dice cuál toca.
- **¿Qué veo?**: una ruleta de pósters que elige por ti entre películas, series, un género o Mi lista, sin repetir lo ya visto.
- **Estrenos**: cuándo sale lo próximo de lo que sigues. Puede avisarte con una notificación.
- **Listas**: las listas de títulos de tus addons, una fila por lista. «Ver todo» abre la lista completa.
- **Buscar**: por título, ID de IMDb (`tt0017136`), ID de TMDb (`tmdb:movie:19`, `tmdb:tv:1399`) o pegando un enlace de cualquiera de las dos webs.
- **Ficha**: sinopsis, tráiler, reparto (toca a alguien para ver su filmografía), puntuaciones, temporadas y episodios. En una película, «Buscar fuentes»; en una serie, toca el episodio.
- **Resultados**: calidad, tamaño, seeds y fuente. Se ordenan por recomendado, calidad, tamaño, seeds o fuente, y se filtran por calidad.
- **Fuentes**: pega la URL de un manifiesto para añadir. Puedes activar, desactivar, eliminar y cambiar la prioridad con las flechas.
- **Bóveda**: pega un magnet, un MP4 o un `.m3u8`, y gestiona los torrents de tu cuenta debrid.
- **Reproductor**: si un enlace falla, prueba otro; al acabar un episodio, pone el siguiente; y si el audio no está en tu idioma, activa subtítulos. Las tres cosas se apagan en Ajustes, «Reproducción». El botón «Subtítulos» cambia tamaño, color y fondo, y los adelanta o atrasa de 0,25 en 0,25 segundos; el desfase vale solo para ese vídeo.
- **Perfiles**: cada uno con su lista. El de niños solo enseña películas G o PG (clasificación de Estados Unidos) y series infantiles o familiares, y para salir pide un PIN. Si lo olvidas, hay que borrar los datos de la app.
- **Pasar a la TV**: la TV enseña un QR; se escanea con el móvil y pasan claves, fuentes y lista. Va cifrado (AES-GCM) con una clave de un solo uso que solo está en el QR.
- **Mi lista**: lo guardado y lo que dejaste a medias.
- **Actualizar**: renueva catálogos y fichas, vuelve a leer los manifiestos de tus fuentes y busca una versión nueva. La APK se verifica con SHA-256 y Android siempre pide confirmación.
- **Ajustes**: cinco temas, debrid, fuentes, idioma, calidad preferida, tamaño máximo, claves y caché.

### Explorar fuentes

En **Fuentes**, el botón «Explorar fuentes» abre dos grupos:

- **Buscadores conocidos** (Torrentio, Comet, TorrentsDB, MediaFusion y AIOStreams). Solo se guardan sus direcciones públicas, sin claves; ninguno viene activado. Buscan en webs públicas de torrents y son servicios de terceros que pueden cambiar o cerrar.
- **Directorios de la comunidad**: el de [stremio-addons.net](https://stremio-addons.net/), leído de la lista que publica su propio addon para Stremio (`/api/addon_catalog/all/stremio-addons.net.json`), y el de Stremio (`https://api.strem.io/addonscollection.json`). Se juntan sin repetir. Se descartan los marcados para adultos, los que lo dicen en su nombre o descripción y los que no sirven a películas o series; ese filtro puede fallar. stremio-addons.net no publica condiciones para reutilizar su lista: pregúntales antes de distribuir la app a gran escala.

«Añadir» la activa al momento. «Configurar» abre la página de la fuente en el navegador; al pulsar *Install* allí, el enlace `stremio://` vuelve a CinePR, que pregunta antes de añadirla. Si tienes Stremio instalado, Android te deja elegir con cuál abrirlo. En una tele sin navegador, configúrala en el móvil y usa Ajustes > Pasar a la TV.

### Tipos de fuente

| Tipo | Qué se pega | Qué hace CinePR |
|---|---|---|
| Addon (protocolo de Stremio) | `https://…/manifest.json` o `stremio://…` | Consulta sus streams (HTTP, HLS y torrents) y muestra sus catálogos en Listas |
| Plugin de CinePR | Un JSON con el formato de [docs/PLUGINS.md](docs/PLUGINS.md) | Consulta la API que describe |
| Repositorio de Cloudstream | `repo.json` o `cloudstreamrepo://…` | Muestra sus extensiones, **sin ejecutarlas** |

Las extensiones de Cloudstream (`.cs3`) son código compilado contra las clases internas de esa app. Ejecutarlas exigiría incluir su biblioteca (GPL-3.0) y correr código de terceros con los permisos de CinePR. Por eso existe el formato de plugin propio, que es solo datos.

**Para probar con contenido legal**, añade el plugin de Internet Archive, que busca en su colección de largometrajes:

```
https://raw.githubusercontent.com/baskettv23/CinePR/main/docs/plugins/internet-archive.json
```

Devuelve torrents, así que necesita un servicio debrid conectado u otra app que abra magnets.

## Diseño

La idea es la taquilla de un cine de pueblo: todo lo que eliges es un **boleto**.

- **Forma**: tarjetas con muescas y línea perforada. La imagen va arriba y los datos en el talón, siempre legibles sobre papel, no encima del póster.
- **Paleta**: verde de monte de noche, papel crema y rojo flamboyán. Los otros temas son Bahía, Coquí, Matiné (claro) y Apagón (negro puro para OLED).
- **Tipografía**: Bungee, creada para rótulos de calle, solo en nombres y títulos. Barlow, inspirada en señales de carretera, en todo el texto.
- **Movimiento**: la rueda gira en perspectiva real, y al entrar en una pantalla la cámara avanza hacia el boleto; al volver, retrocede. Se puede apagar en Ajustes.

## Estructura

| Módulo | Contenido |
|---|---|
| `app` | Pantallas Compose, tema, navegación y arranque |
| `core` | Red, almacén cifrado, ajustes, biblioteca e idiomas |
| `metadata` | TMDb y OMDb |
| `debrid` | Real-Debrid y TorBox tras una interfaz común, `DebridService` |
| `sources` | Addons, plugins, repositorios, lectura y orden de resultados |
| `player` | Reproductor con Media3 ExoPlayer |
| `updater` | GitHub Releases, verificación e instalación |

`app` depende de todos; los demás solo dependen de `core`. Los textos llevan su traducción al lado con `tr("español", "inglés")` porque también los módulos sin interfaz generan mensajes visibles.

## Subir a GitHub y publicar una versión

### Automático

Cada `push` a `main` ejecuta `.github/workflows/build.yml`: pasa las pruebas, compila, firma y crea un release `v1.0.N` con `CinePR.apk` y su SHA-256. Si haces un fork, cambia `GITHUB_REPO` en `app/build.gradle.kts` para que el botón de actualizar mire tu repositorio.

### Desde cero, a mano

1. Crea un repositorio vacío en <https://github.com/new>.
2. En la carpeta del proyecto:

   ```bash
   git init -b main
   git add .
   git status            # comprueba que NO aparece secrets.properties
   git commit -m "Primera versión"
   git remote add origin https://github.com/TU_USUARIO/CinePR.git
   git push -u origin main
   ```
3. Espera a que termine la pestaña **Actions**. El release aparece en **Releases**.
4. Para publicarlo tú sin Actions: compila con `./gradlew :app:assembleRelease`, ve a **Releases, Draft a new release**, crea la etiqueta `v1.0.1`, adjunta la APK con el nombre `CinePR.apk` y pulsa **Publish release**.

### La llave de firma

Android solo actualiza una app si la versión nueva tiene la **misma firma**. La primera compilación crea una llave y la guarda en la caché de GitHub Actions. Es cómodo, pero frágil: si la caché se borra (por ejemplo, porque GitHub desactiva las tareas programadas tras 60 días sin actividad), habrá que desinstalar la app para poner la siguiente versión. Además, en un repositorio público no apruebes Actions de un pull request ajeno sin leerlo, porque podría leer esa caché.

Para una distribución seria, crea tu llave y guárdala como secretos del repositorio (Settings, Secrets and variables, Actions):

```bash
keytool -genkeypair -keystore cinepr.jks -alias cinepr -keyalg RSA -keysize 3072 -validity 10000
base64 -w0 cinepr.jks     # en macOS: base64 -i cinepr.jks
```

- `CINEPR_KEYSTORE_BASE64`: la salida del segundo comando
- `CINEPR_STORE_PASSWORD`: la contraseña que elegiste (la misma para la llave)

Guarda una copia de `cinepr.jks` fuera del repositorio.

## Aspectos legales que debes revisar

Esto no es asesoría legal. Las condiciones cambian: lee las vigentes antes de distribuir la app.

- **TMDb** ([condiciones de la API](https://www.themoviedb.org/api-terms-of-use), [preguntas frecuentes](https://developer.themoviedb.org/docs/faq)). Gratis solo para uso no comercial; con anuncios, pagos o suscripción necesitas un acuerdo. Exige mostrar su aviso, que ya está en Ajustes, y **también su logo**, que falta: descárgalo de su web y añádelo a «Acerca de». Prohíbe guardar datos más de seis meses; CinePR guarda 7 días como máximo.
- **OMDb** ([condiciones](https://www.omdbapi.com/legal.htm)). Los términos de la web limitan el uso a fines personales y no comerciales. No detallan la API por separado: si vas a distribuir la app, consúltales.
- **Real-Debrid** ([condiciones](https://real-debrid.com/terms), [API](https://api.real-debrid.com/)). La cuenta es personal y no debe usarse desde varias IP a la vez. Su documentación pide no usar el token privado en aplicaciones públicas: por eso la app ofrece conectar con un código (OAuth) y es la opción preferible. Bloquea archivos señalados por derechos de autor.
- **TorBox** ([web](https://torbox.app), [API](https://api-docs.torbox.app/)). Revisa sus condiciones, su política de privacidad y los límites de tu plan.
- **Marcadores de ESPN**. Salen del servicio que usa su propia web, que no está documentado ni autorizado de forma expresa para otras apps: puede cambiar o cerrarse, y conviene un proveedor con contrato si vas a distribuir la app. Los nombres y logos de equipos y ligas son marcas de sus dueños.
- **Colecciones importadas**. Los archivos y sus portadas son de quien los hizo; el de Kaptain no indica licencia. Por eso no van dentro de la app: los baja cada usuario. Pide permiso antes de incluirlos o de anunciar la app con ellos.
- **Listas de canales**. Usa solo listas de un servicio con derecho a emitir esos canales. Muchas listas que se venden baratas no lo tienen.
- **OpenSubtitles**. Los subtítulos vienen de su addon público para Stremio y de los addons que añadas. Es un servicio de terceros sin garantía; revisa sus condiciones en su web antes de distribuir la app.
- **BetterPosters** (btttr.cc). Servicio de terceros que genera los pósters con género y nota. Recibe el ID de IMDb de lo que aparece en pantalla y tu IP. Se apaga en Ajustes, «Aspecto». Si lo mantienes al distribuir, pide permiso a su autor.
- **Contenido**. Descargar o ver obras protegidas sin permiso es ilegal en muchos países, y usar un servicio debrid no lo cambia. Quien añade una fuente responde de lo que reproduce. Quien distribuye la app con fuentes ya puestas, o la anuncia para ver contenido sin licencia, asume su propia responsabilidad.
- **Caribbean Cinemas**. CinePR no está afiliada al cine. La cartelera se lee de su web, que no publica una API ni encontramos condiciones para reutilizar sus datos; su `robots.txt` permite las páginas que se leen. Si vas a distribuir la app, pídeles permiso. Si cambian la web, esta sección puede dejar de funcionar.
- **Buscadores de «Explorar fuentes»**. Torrentio, Comet, TorrentsDB, MediaFusion y AIOStreams dan sobre todo enlaces a torrents públicos, y mucho de ese contenido no tiene licencia. Antes de distribuir la app, valora quitarlos (`KnownSources.kt`): enseñarlos dentro de la app aumenta tu responsabilidad.
- **Tiendas**. Google Play revisa con severidad los clientes de torrents y las apps que se actualizan fuera de la tienda.
- **Fuentes tipográficas**. Bungee y Barlow usan la SIL Open Font License; sus textos están en `docs/fuentes`.

## Qué está comprobado y qué no

- Comprobado en cada versión: compilación y pruebas unitarias de lectura de addons, plugins, orden de resultados, elección de archivos y comparación de versiones.
- Comprobado en un emulador contra un TMDb y un addon **simulados** (`.github/workflows/prueba-visual.yml`): menú, fichas, fuentes, reproducción HLS, ajustes, idioma y manejo con teclas de mando.
- **Real-Debrid**: escrito según su documentación oficial, pero no probado con una cuenta real. Dos puntos no están detallados allí: que los enlaces sigan el orden de los archivos seleccionados y la respuesta cuando la lista está vacía.
- **TorBox**: escrito a partir de una referencia de terceros que resume su API y de una integración anterior. No probado con una cuenta real. `requestdl` exige la clave en la URL.
- **Listos en TorBox**: `checkcached` y `add_only_if_cached` se tomaron de documentación de terceros. En Real-Debrid no se consulta: la app añade el torrent y, si no está listo en unos segundos, lo quita.
- **OpenSubtitles y BetterPosters**: se comprobó en vivo el formato de una respuesta de cada uno, fuera de la app.
- **Fila «Seguir viendo» del Google TV**: no está hecha. [Google exige aprobar antes cada app](https://developer.android.com/training/tv/discovery/watch-next-add-programs) para mostrarla.
- **Colecciones**: el formato de Nuvio no está documentado; se dedujo de un archivo publicado. Los números de cada servicio de streaming en TMDb no se comprobaron contra la API y pueden cambiar; usan el catálogo de Estados Unidos.
- **Deportes**: se vieron en vivo las respuestas de ESPN para la NBA y la UFC, no las de las demás ligas. La cuenta Xtream sigue el formato habitual de esos servidores y se probó contra uno simulado, no contra uno real.
- **Internet Archive**: se comprobó que su buscador devuelve el hash del torrent (`btih`). No se probó la descarga completa a través de un servicio debrid.
- **Cloudstream**: los campos de `repo.json` y `plugins.json` se tomaron de su código fuente.
- **Límites conocidos**: el perfil de niños depende de que TMDb tenga bien clasificado cada título, así que no sustituye a un adulto; y la app no descarga torrents en el propio equipo (hace falta un servicio debrid).
