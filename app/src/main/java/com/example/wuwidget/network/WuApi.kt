package com.example.wuwidget.network

import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

data class DailyForecastResponse(
    val dayOfWeek: List<String>?,
    val validTimeLocal: List<String>?,
    val temperatureMax: List<Int?>?,
    val temperatureMin: List<Int?>?,
    val calendarDayTemperatureMax: List<Int?>?,
    val calendarDayTemperatureMin: List<Int?>?,
    val qpf: List<Double?>?,
    val qpfSnow: List<Double?>?,
    val daypart: List<DaypartData>?
)

data class DaypartData(
    val daypartName: List<String?>?,
    val iconCode: List<Int?>?,
    val cloudCover: List<Int?>?,
    val precipChance: List<Int?>?,
    val windSpeed: List<Int?>?,
    val windDirection: List<Int?>?,
    val temperature: List<Int?>?,
    val wxPhraseShort: List<String?>?
)

data class LocationSearchResponse(
    val location: LocationSearchData?
)

data class LocationSearchData(
    val address: List<String?>?,
    val adminDistrict: List<String?>?,
    val city: List<String?>?,
    val country: List<String?>?,
    val displayName: List<String?>?,
    val latitude: List<Double?>?,
    val longitude: List<Double?>?
)

data class LocationPointResponse(
    val location: LocationPointData?
)

data class LocationPointData(
    val address: String?,
    val adminDistrict: String?,
    val city: String?,
    val country: String?,
    val displayName: String?,
    val latitude: Double?,
    val longitude: Double?
)

data class LocationSearchResult(
    val name: String,
    val fullAddress: String,
    val geocode: String
)

fun LocationSearchResponse.toSearchResults(): List<LocationSearchResult> {
    val loc = location ?: return emptyList()
    val cities = loc.city ?: loc.displayName ?: loc.address ?: return emptyList()
    val list = mutableListOf<LocationSearchResult>()
    for (i in cities.indices) {
        val cityName = loc.city?.getOrNull(i)?.takeIf { it.isNotBlank() }
            ?: loc.displayName?.getOrNull(i)?.takeIf { it.isNotBlank() }
            ?: loc.adminDistrict?.getOrNull(i)?.takeIf { it.isNotBlank() }
            ?: continue
        val countryName = loc.country?.getOrNull(i)?.takeIf { it.isNotBlank() } ?: ""
        val fullAddr = loc.address?.getOrNull(i)?.takeIf { it.isNotBlank() }
            ?: if (countryName.isNotBlank()) "$cityName, $countryName" else cityName
        val lat = loc.latitude?.getOrNull(i)
        val lon = loc.longitude?.getOrNull(i)
        if (lat != null && lon != null) {
            val geo = String.format(java.util.Locale.US, "%.2f,%.2f", lat, lon)
            list.add(LocationSearchResult(name = cityName, fullAddress = fullAddr, geocode = geo))
        }
    }
    return list
}

fun LocationPointResponse.getSettlementName(): String? {
    val loc = location ?: return null
    return loc.city?.takeIf { it.isNotBlank() }
        ?: loc.displayName?.takeIf { it.isNotBlank() }
        ?: loc.adminDistrict?.takeIf { it.isNotBlank() }
}

data class HourlyForecastResponse(
    val dayOfWeek: List<String>?,
    val validTimeLocal: List<String>?,
    val temperature: List<Int?>?,
    val pop: List<Int?>?,
    val qpf: List<Double?>?,
    val qpfRain: List<Double?>?,
    val qpfSnow: List<Double?>?,
    val windSpeed: List<Int?>?,
    val windDirection: List<Int?>?,
    val iconCode: List<Int?>?,
    val cloudCover: List<Int?>?,
    val wxPhraseShort: List<String?>?
)

data class AlertsHeadlinerResponse(
    val alerts: List<AlertItemData>?
)

data class AlertItemData(
    val eventDescription: String?,
    val headlineText: String?,
    val severityCode: Int?,
    val validUntilLocal: String?
)

interface WuApiService {
    @GET("v3/wx/forecast/daily/5day")
    suspend fun get5DayForecast(
        @Query("geocode") geocode: String,
        @Query("format") format: String = "json",
        @Query("units") units: String = "m",
        @Query("language") language: String = "ru-RU",
        @Query("apiKey") apiKey: String
    ): DailyForecastResponse

    @GET("v3/wx/forecast/hourly/10day")
    suspend fun get10DayHourlyForecast(
        @Query("geocode") geocode: String,
        @Query("format") format: String = "json",
        @Query("units") units: String = "m",
        @Query("language") language: String = "ru-RU",
        @Query("apiKey") apiKey: String
    ): HourlyForecastResponse

    @GET("v3/wx/forecast/hourly/2day")
    suspend fun get2DayHourlyForecast(
        @Query("geocode") geocode: String,
        @Query("format") format: String = "json",
        @Query("units") units: String = "m",
        @Query("language") language: String = "ru-RU",
        @Query("apiKey") apiKey: String
    ): HourlyForecastResponse

    @GET("v3/wx/alerts/headliner")
    suspend fun getAlertsHeadliner(
        @Query("geocode") geocode: String,
        @Query("format") format: String = "json",
        @Query("language") language: String = "ru-RU",
        @Query("apiKey") apiKey: String
    ): AlertsHeadlinerResponse

    @GET("v3/location/search")
    suspend fun searchLocation(
        @Query("query") query: String,
        @Query("locationType") locationType: String = "city",
        @Query("format") format: String = "json",
        @Query("language") language: String = "ru-RU",
        @Query("apiKey") apiKey: String
    ): LocationSearchResponse

    @GET("v3/location/point")
    suspend fun getLocationPoint(
        @Query("geocode") geocode: String,
        @Query("format") format: String = "json",
        @Query("language") language: String = "ru-RU",
        @Query("apiKey") apiKey: String
    ): LocationPointResponse
}

object WuClient {
    val api: WuApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.weather.com/")
            .client(SharedHttpClient.instance)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(WuApiService::class.java)
    }
}
