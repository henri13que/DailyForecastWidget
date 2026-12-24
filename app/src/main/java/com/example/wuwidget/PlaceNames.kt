package com.example.wuwidget

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/** Names a place with the phone's own geocoder, which needs no key. */
internal object PlaceNames {
    private const val TIMEOUT_MILLIS = 6_000L

    /** Null when the phone has no geocoder, there is no network or the place has no name, such as the open sea. */
    suspend fun find(context: Context, geocode: String, isEn: Boolean): String? {
        val (latitude, longitude) = geocode.split(",").mapNotNull { it.trim().toDoubleOrNull() }
            .takeIf { it.size == 2 } ?: return null
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.forLanguageTag(if (isEn) "en-US" else "ru-RU"))
        val addresses = withTimeoutOrNull(TIMEOUT_MILLIS) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine<List<Address>> { continuation ->
                    val listener = object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (continuation.isActive) continuation.resume(addresses)
                        }

                        override fun onError(errorMessage: String?) {
                            if (continuation.isActive) continuation.resume(emptyList())
                        }
                    }
                    runCatching { geocoder.getFromLocation(latitude, longitude, MAX_RESULTS, listener) }
                        .onFailure { if (continuation.isActive) continuation.resume(emptyList()) }
                }
            } else {
                withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    runCatching { geocoder.getFromLocation(latitude, longitude, MAX_RESULTS) }.getOrNull()
                }
            }
        }.orEmpty()
        return choose(addresses.map { listOf(it.locality, it.subAdminArea, it.adminArea) })
    }

    /** The nearest address may lack a town, so a town from any address goes before a district or a region. */
    internal fun choose(places: List<List<String?>>): String? =
        (0..2).firstNotNullOfOrNull { level ->
            places.firstNotNullOfOrNull { place -> place.getOrNull(level)?.trim()?.takeIf { it.isNotEmpty() } }
        }

    private const val MAX_RESULTS = 5
}
