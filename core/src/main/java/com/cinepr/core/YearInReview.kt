package com.cinepr.core

import kotlinx.serialization.Serializable
import java.util.Calendar

/** Una película o un episodio que se puso en CinePR: para el resumen del año. */
@Serializable
data class Watched(
    val title: Title,
    /** Lo más lejos que se llegó. */
    val ms: Long = 0,
    val done: Boolean = false,
    val at: Long = 0,
)

/** El año en números. Solo cuenta lo que se reprodujo aquí, no lo marcado a mano como visto. */
data class YearInReview(val year: Int, val ms: Long, val movies: Int, val episodes: Int, val top: List<TopTitle>) {
    data class TopTitle(val title: Title, val ms: Long)

    val isEmpty: Boolean get() = top.isEmpty()

    companion object {
        /** Menos de esto es haber abierto algo y cerrarlo. */
        private const val MIN_MS = 60_000L

        fun of(year: Int, log: Map<String, Watched>): YearInReview {
            val calendar = Calendar.getInstance()
            val mine = log.filterValues { w -> w.ms >= MIN_MS && calendar.run { timeInMillis = w.at; get(Calendar.YEAR) } == year }
            val top = mine.values.groupBy { it.title.key }.map { (_, l) -> TopTitle(l.first().title, l.sumOf { it.ms }) }.sortedByDescending { it.ms }
            return YearInReview(
                year = year,
                ms = mine.values.sumOf { it.ms },
                movies = mine.values.count { it.title.type == MediaType.MOVIE },
                episodes = mine.values.count { it.title.type == MediaType.TV },
                top = top,
            )
        }

        /** De diciembre a enero se enseña el año que acaba; [month] de 1 a 12. */
        fun yearToShow(year: Int, month: Int): Int = if (month == 1) year - 1 else year

        fun inSeason(month: Int): Boolean = month == 12 || month == 1
    }
}
