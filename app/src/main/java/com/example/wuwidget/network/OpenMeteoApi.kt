package com.example.wuwidget.network

import com.google.gson.annotations.SerializedName
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

data class OpenMeteoForecastResponse(
    val hourly: OpenMeteoHourly?,
    val daily: OpenMeteoDaily?,
    val current: OpenMeteoCurrent?,
    val timezone: String?
)

data class OpenMeteoCurrent(
    @SerializedName("temperature_2m") val temperature: Double?,
    @SerializedName("apparent_temperature") val apparentTemperature: Double?,
    @SerializedName("relative_humidity_2m") val humidity: Int?,
    @SerializedName("surface_pressure") val pressure: Double?,
    @SerializedName("weather_code") val weatherCode: Int?
)

data class OpenMeteoHourly(
    val time: List<String>?,
    @SerializedName("temperature_2m") val temperature: List<Double?>?,
    @SerializedName("apparent_temperature") val apparentTemperature: List<Double?>?,
    @SerializedName("precipitation_probability") val precipitationProbability: List<Double?>?,
    val rain: List<Double?>?,
    val showers: List<Double?>?,
    val snowfall: List<Double?>?,
    @SerializedName("weather_code") val weatherCode: List<Int?>?,
    @SerializedName("wind_speed_10m") val windSpeed: List<Double?>?,
    @SerializedName("wind_gusts_10m") val windGusts: List<Double?>?,
    @SerializedName("wind_direction_10m") val windDirection: List<Double?>?,
    @SerializedName("cloud_cover") val cloudCover: List<Double?>?,
    @SerializedName("uv_index") val uvIndex: List<Double?>?,
    @SerializedName("surface_pressure") val pressure: List<Double?>?,
    @SerializedName("relative_humidity_2m") val humidity: List<Double?>?
)

data class OpenMeteoDaily(
    val time: List<String>?,
    @SerializedName("temperature_2m_max") val temperatureMax: List<Double?>?,
    @SerializedName("temperature_2m_min") val temperatureMin: List<Double?>?,
    @SerializedName("sunrise") val sunrise: List<String?>?,
    @SerializedName("sunset") val sunset: List<String?>?,
    @SerializedName("weather_code") val weatherCode: List<Int?>?,
    @SerializedName("precipitation_probability_max") val precipitationProbabilityMax: List<Double?>?,
    @SerializedName("rain_sum") val rainSum: List<Double?>?,
    @SerializedName("showers_sum") val showersSum: List<Double?>?,
    @SerializedName("snowfall_sum") val snowfallSum: List<Double?>?
)

interface OpenMeteoApiService {
    @GET("v1/forecast")
    suspend fun getForecast(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("hourly") hourly: String =
            "temperature_2m,apparent_temperature,precipitation_probability,rain,showers,snowfall,weather_code,wind_speed_10m,wind_gusts_10m,wind_direction_10m,cloud_cover,uv_index,surface_pressure,relative_humidity_2m",
        @Query("daily") daily: String =
            "temperature_2m_max,temperature_2m_min,sunrise,sunset,weather_code,precipitation_probability_max,rain_sum,showers_sum,snowfall_sum",
        @Query("current") current: String = "temperature_2m,apparent_temperature,relative_humidity_2m,surface_pressure,weather_code",
        @Query("timezone") timezone: String = "auto",
        @Query("forecast_days") forecastDays: Int = 5,
        @Query("temperature_unit") temperatureUnit: String = "celsius",
        @Query("wind_speed_unit") windSpeedUnit: String = "kmh",
        @Query("precipitation_unit") precipitationUnit: String = "mm"
    ): OpenMeteoForecastResponse
}

object OpenMeteoClient {
    val api: OpenMeteoApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.open-meteo.com/")
            .client(SharedHttpClient.instance)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(OpenMeteoApiService::class.java)
    }
}
