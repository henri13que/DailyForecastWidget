package com.example.wuwidget.network

import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.Locale

data class GeocodingResponse(val results: List<GeocodingPlace>?)

data class GeocodingPlace(
    val name: String?,
    val latitude: Double?,
    val longitude: Double?,
    val country: String?,
    val admin1: String?
)

fun GeocodingResponse.toSearchResults(): List<LocationSearchResult> = results.orEmpty().mapNotNull { place ->
    val name = place.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
    val latitude = place.latitude ?: return@mapNotNull null
    val longitude = place.longitude ?: return@mapNotNull null
    LocationSearchResult(
        name = name,
        fullAddress = listOfNotNull(name, place.admin1, place.country).filter { it.isNotBlank() }.distinct().joinToString(", "),
        geocode = String.format(Locale.US, "%.2f,%.2f", latitude, longitude)
    )
}.distinctBy { it.geocode }

/** City search that needs no key. */
interface OpenMeteoGeocodingApiService {
    @GET("v1/search")
    suspend fun search(
        @Query("name") name: String,
        @Query("language") language: String,
        @Query("count") count: Int = 10,
        @Query("format") format: String = "json"
    ): GeocodingResponse
}

object OpenMeteoGeocodingClient {
    val api: OpenMeteoGeocodingApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://geocoding-api.open-meteo.com/")
            .client(SharedHttpClient.instance)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(OpenMeteoGeocodingApiService::class.java)
    }
}
