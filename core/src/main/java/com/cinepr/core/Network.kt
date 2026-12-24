package com.cinepr.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import okhttp3.Cache
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.util.concurrent.TimeUnit

/** Red compartida. Sin interceptor de registro: las URL y cabeceras pueden llevar claves. */
object Network {
    @OptIn(ExperimentalSerializationApi::class)
    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }

    /** Horas que se conservan los metadatos. TMDb prohíbe pasar de 6 meses; el máximo de la app es 7 días. */
    @Volatile
    var metadataTtlHours: Int = 24

    /** Cliente sin caché, para debrid, fuentes y descargas. */
    fun baseClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Cliente con caché en disco para TMDb y OMDb. */
    fun metadataClient(context: Context, base: OkHttpClient, cacheMb: Int): OkHttpClient = base.newBuilder()
        .cache(Cache(File(context.cacheDir, "metadata"), cacheMb * 1024L * 1024L))
        .addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            if (!response.isSuccessful) return@addNetworkInterceptor response
            response.newBuilder()
                .removeHeader("Pragma")
                .removeHeader("Vary")
                .header("Cache-Control", "private, max-age=${metadataTtlHours * 3600}")
                .build()
        }
        .build()

    fun retrofit(baseUrl: String, client: OkHttpClient): Retrofit = Retrofit.Builder()
        .baseUrl(baseUrl)
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()

    /** GET de texto con límite de tamaño, para no agotar la memoria con una URL equivocada. */
    suspend fun getText(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long = 8L * 1024 * 1024,
    ): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) throw UserFacingException(httpMessage(r.code))
            val source = r.body?.source() ?: return@use ""
            source.request(maxBytes + 1)
            if (source.buffer.size > maxBytes) {
                throw UserFacingException(tr("La respuesta es demasiado grande", "The response is too large"))
            }
            source.buffer.readUtf8()
        }
    }
}
