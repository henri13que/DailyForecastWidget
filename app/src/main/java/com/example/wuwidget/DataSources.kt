package com.example.wuwidget

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp

internal const val OPEN_METEO_URL = "https://open-meteo.com/"

/** Credits that the licences of the data require: CC BY 4.0 for Open-Meteo and GeoNames, and a mention of CAMS. */
@Composable
internal fun DataSources(isEn: Boolean) {
    val styles = TextLinkStyles(
        SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
    )
    fun AnnotatedString.Builder.link(text: String, url: String) =
        withLink(LinkAnnotation.Url(url, styles)) { append(text) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            if (isEn) "Data sources" else "Источники данных",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        listOf(
            buildAnnotatedString {
                append(if (isEn) "Weather: " else "Погода: ")
                link("Open-Meteo.com", OPEN_METEO_URL)
                append(if (isEn) ", licence " else ", лицензия ")
                link("CC BY 4.0", "https://creativecommons.org/licenses/by/4.0/")
                append(
                    if (isEn) ". The app rounds and sums up the data."
                    else ". Приложение округляет и суммирует данные."
                )
            },
            buildAnnotatedString {
                append(if (isEn) "Air quality and pollen: " else "Качество воздуха и пыльца: ")
                link("Copernicus Atmosphere Monitoring Service (CAMS)", "https://atmosphere.copernicus.eu/")
                append(if (isEn) " through Open-Meteo." else " через Open-Meteo.")
            },
            buildAnnotatedString {
                append(if (isEn) "City search: " else "Поиск городов: ")
                link("GeoNames", "https://www.geonames.org/")
                append(if (isEn) " through Open-Meteo." else " через Open-Meteo.")
            },
            buildAnnotatedString {
                append(if (isEn) "Aurora: " else "Полярное сияние: ")
                link("NOAA Space Weather Prediction Center", "https://www.swpc.noaa.gov/")
                append(".")
            }
        ).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
