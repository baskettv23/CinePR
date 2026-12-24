# Plugins de CinePR

Un plugin es un archivo JSON publicado en cualquier URL. Describe a qué API preguntar y en qué campos de su respuesta están los datos. No contiene código.

```json
{
  "cinepr": 1,
  "name": "Mi fuente",
  "description": "Qué ofrece",
  "version": "1.0",
  "movie": "https://api.ejemplo.org/buscar?q={title}&anio={year}",
  "series": "https://api.ejemplo.org/buscar?q={title}%20S{season2}E{episode2}",
  "headers": { "Accept": "application/json" },
  "results": "data.items",
  "fields": {
    "title": "nombre",
    "url": "https://cdn.ejemplo.org/{id}.mp4",
    "size": "bytes",
    "seeds": "stats.seeders",
    "quality": "resolucion",
    "detail": "autor"
  }
}
```

## Campos principales

| Campo | Obligatorio | Significado |
|---|---|---|
| `cinepr` | Sí | Versión del formato: `1` |
| `name` | Sí | Nombre visible |
| `movie`, `series` | Al menos uno | URL de búsqueda, con variables entre llaves |
| `headers` | No | Cabeceras HTTP para la búsqueda |
| `results` | No | Ruta a la lista de resultados. Sin ella, la respuesta debe ser ya una lista |
| `fields` | Sí | Dónde está cada dato |

## Variables de búsqueda

`{title}`, `{originalTitle}`, `{year}`, `{imdb}`, `{tmdb}` y, en series, `{season}`, `{episode}`, `{season2}` y `{episode2}` (con dos cifras). Se codifican para URL automáticamente. Si falta un dato que la plantilla usa, la fuente no se consulta para ese título.

## Datos de cada resultado

`title` es obligatorio, y hace falta al menos uno de `url` (HTTP o HLS), `magnet` o `infoHash`. `size`, `seeds`, `quality` y `detail` son opcionales: si faltan, CinePR intenta leerlos del título.

Cada valor puede ser:

- una **ruta**: `"stats.seeders"` o `"archivos.0.enlace"`
- una **plantilla**: `"https://cdn.ejemplo.org/{id}.mp4"`

`size` acepta bytes (`734003200`) o texto (`"700 MB"`).

Ejemplo real: [internet-archive.json](plugins/internet-archive.json).
