package com.cinepr.core

/** Épocas con su propia entrada. En Puerto Rico la Navidad sigue tras Reyes, con las octavitas. */
enum class Season {
    NONE, CHRISTMAS, NEW_YEAR, KINGS, HALLOWEEN;

    companion object {
        /** [month] de 1 a 12. */
        fun of(month: Int, day: Int): Season = when {
            (month == 12 && day == 31) || (month == 1 && day == 1) -> NEW_YEAR
            month == 1 && day in 5..7 -> KINGS
            month == 12 || (month == 1 && day <= 14) -> CHRISTMAS
            month == 10 && day >= 24 -> HALLOWEEN
            else -> NONE
        }
    }
}
