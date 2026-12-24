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

/** Still picture of the weather glass for widgets, made by tools/render_widget_backgrounds.py. */
@DrawableRes
internal fun Sky.glass(isNight: Boolean, isTall: Boolean): Int = if (isNight) {
    when (this) {
        Sky.CLEAR -> if (isTall) R.drawable.widget_glass_clear_night_tall else R.drawable.widget_glass_clear_night_wide
        Sky.PARTLY_CLOUDY -> if (isTall) R.drawable.widget_glass_partly_night_tall else R.drawable.widget_glass_partly_night_wide
        Sky.CLOUDY, Sky.WIND -> if (isTall) R.drawable.widget_glass_cloudy_night_tall else R.drawable.widget_glass_cloudy_night_wide
        Sky.RAIN, Sky.THUNDER -> if (isTall) R.drawable.widget_glass_rain_night_tall else R.drawable.widget_glass_rain_night_wide
        Sky.SNOW -> if (isTall) R.drawable.widget_glass_snow_night_tall else R.drawable.widget_glass_snow_night_wide
        Sky.FOG -> if (isTall) R.drawable.widget_glass_fog_night_tall else R.drawable.widget_glass_fog_night_wide
    }
} else {
    when (this) {
        Sky.CLEAR -> if (isTall) R.drawable.widget_glass_clear_day_tall else R.drawable.widget_glass_clear_day_wide
        Sky.PARTLY_CLOUDY -> if (isTall) R.drawable.widget_glass_partly_day_tall else R.drawable.widget_glass_partly_day_wide
        Sky.CLOUDY, Sky.WIND -> if (isTall) R.drawable.widget_glass_cloudy_day_tall else R.drawable.widget_glass_cloudy_day_wide
        Sky.RAIN, Sky.THUNDER -> if (isTall) R.drawable.widget_glass_rain_day_tall else R.drawable.widget_glass_rain_day_wide
        Sky.SNOW -> if (isTall) R.drawable.widget_glass_snow_day_tall else R.drawable.widget_glass_snow_day_wide
        Sky.FOG -> if (isTall) R.drawable.widget_glass_fog_day_tall else R.drawable.widget_glass_fog_day_wide
    }
}
