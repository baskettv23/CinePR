package com.cinepr.app.ui

import androidx.annotation.DrawableRes
import com.cinepr.app.R
import com.cinepr.core.tr

/** Ilustraciones propias del tema Puerto Rico, apaisadas y verticales. Van en la app: no hace falta internet. */
enum class Scene(@DrawableRes private val wide: Int, @DrawableRes private val tall: Int) {
    SAN_JUAN(R.drawable.pr_sanjuan_wide, R.drawable.pr_sanjuan_tall),
    YUNQUE(R.drawable.pr_yunque_wide, R.drawable.pr_yunque_tall),
    BEACH(R.drawable.pr_playa_wide, R.drawable.pr_playa_tall),
    BIO_BAY(R.drawable.pr_bahia_wide, R.drawable.pr_bahia_tall);

    fun image(isWide: Boolean): Int = if (isWide) wide else tall

    val label: String
        get() = when (this) {
            SAN_JUAN -> tr("Viejo San Juan", "Old San Juan")
            YUNQUE -> "El Yunque"
            BEACH -> tr("Playa de Puerto Rico", "Puerto Rico beach")
            BIO_BAY -> tr("Bahía bioluminiscente", "Bioluminescent bay")
        }
}
