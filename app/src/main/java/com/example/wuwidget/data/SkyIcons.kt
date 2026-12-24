package com.example.wuwidget.data

import androidx.annotation.DrawableRes
import com.example.wuwidget.R

@DrawableRes
internal fun Sky.icon(isNight: Boolean): Int = when (this) {
    Sky.CLEAR -> if (isNight) R.drawable.ic_sky_clear_night else R.drawable.ic_sky_clear_day
    Sky.PARTLY_CLOUDY -> if (isNight) R.drawable.ic_sky_partly_night else R.drawable.ic_sky_partly_day
    Sky.CLOUDY -> R.drawable.ic_sky_cloudy
    Sky.RAIN -> R.drawable.ic_sky_rain
    Sky.SNOW -> R.drawable.ic_sky_snow
    Sky.THUNDER -> R.drawable.ic_sky_thunder
    Sky.FOG, Sky.WIND -> R.drawable.ic_sky_fog
}
