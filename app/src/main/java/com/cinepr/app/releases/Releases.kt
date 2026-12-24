package com.cinepr.app.releases

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cinepr.app.AppContainer
import com.cinepr.app.CineApp
import com.cinepr.app.MainActivity
import com.cinepr.app.R
import com.cinepr.core.LibraryData
import com.cinepr.core.MediaType
import com.cinepr.core.Title
import com.cinepr.core.getOrNull
import com.cinepr.core.tr
import com.cinepr.metadata.TitleDetail
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Algo de la lista del usuario que se estrena en [date] (aaaa-mm-dd). */
data class Release(val title: Title, val date: String, val note: String) {
    val key: String get() = "${title.key}:$date"
}

object Releases {
    private const val RECENT_DAYS = 7

    /** Lo que sale pronto y lo que salió esta semana, de lo guardado y lo que está a medias. */
    suspend fun load(container: AppContainer, library: LibraryData = container.library.data.value): List<Release> = coroutineScope {
        val gate = Semaphore(6)
        val from = day(-RECENT_DAYS)
        (library.saved + library.watching.map { it.title }).distinctBy { it.key }.take(80)
            .map { t -> async { gate.withPermit { container.metadata.detail(t.type, t.id).getOrNull()?.let { of(it, from) } }.orEmpty() } }
            .awaitAll().flatten().sortedBy { it.date }
    }

    fun of(d: TitleDetail, from: String): List<Release> =
        if (d.title.type == MediaType.MOVIE) {
            listOfNotNull(d.releaseDate?.takeIf { it >= from }?.let { Release(d.title, it, tr("Estreno", "Release")) })
        } else {
            listOfNotNull(d.lastEpisode, d.nextEpisode).mapNotNull { e ->
                e.airDate?.takeIf { it >= from }?.let { Release(d.title, it, tr("T${e.season} E${e.number}", "S${e.season} E${e.number}")) }
            }.distinctBy { it.key }
        }

    fun day(offset: Int): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() + offset * 86_400_000L))

    fun schedule(context: Context, on: Boolean) {
        val manager = WorkManager.getInstance(context)
        if (!on) {
            manager.cancelUniqueWork(WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<ReleaseWorker>(12, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        manager.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private const val WORK = "estrenos"
}

/** Dos veces al día mira si hoy o ayer salió algo de la lista y avisa una sola vez de cada cosa. */
class ReleaseWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as CineApp).container
        val prefs = applicationContext.getSharedPreferences("cinepr_releases", Context.MODE_PRIVATE)
        val told = prefs.getStringSet("told", emptySet()).orEmpty()
        val today = Releases.day(0)
        val fresh = Releases.load(container).filter { it.date in Releases.day(-1)..today && it.key !in told }
        fresh.forEach(::notify)
        // Las claves acaban en la fecha: se olvidan las de hace más de una semana.
        val limit = Releases.day(-8)
        prefs.edit().putStringSet("told", (told + fresh.map { it.key }).filter { it.takeLast(10) >= limit }.toSet()).apply()
        return Result.success()
    }

    private fun notify(r: Release) {
        val c = applicationContext
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (Build.VERSION.SDK_INT >= 26) {
            c.getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel(CHANNEL, tr("Estrenos", "Releases"), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_ticket)
            .setContentTitle(r.title.name)
            .setContentText(tr("Ya salió: ${r.note}", "Out now: ${r.note}"))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(c).notify(r.key.hashCode(), n)
    }

    private companion object {
        const val CHANNEL = "estrenos"
    }
}
