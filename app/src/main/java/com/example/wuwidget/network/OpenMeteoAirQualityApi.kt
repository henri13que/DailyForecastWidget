package com.example.wuwidget.network

import com.google.gson.annotations.SerializedName
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query

data class AirQualityResponse(
    @SerializedName("latitude") val latitude: Double?,
    @SerializedName("longitude") val longitude: Double?,
    @SerializedName("timezone") val timezone: String?,
    @SerializedName("current") val current: AirQualityCurrent?,
    @SerializedName("hourly") val hourly: AirQualityHourly?
)

data class AirQualityCurrent(
    @SerializedName("european_aqi") val europeanAqi: Double?,
    @SerializedName("pm2_5") val pm25: Double?,
    @SerializedName("pm10") val pm10: Double?,
    @SerializedName("nitrogen_dioxide") val nitrogenDioxide: Double?,
    @SerializedName("ozone") val ozone: Double?,
    @SerializedName("alder_pollen") val alderPollen: Double?,
    @SerializedName("birch_pollen") val birchPollen: Double?,
    @SerializedName("grass_pollen") val grassPollen: Double?,
    @SerializedName("mugwort_pollen") val mugwortPollen: Double?,
    @SerializedName("olive_pollen") val olivePollen: Double?,
    @SerializedName("ragweed_pollen") val ragweedPollen: Double?
)

data class AirQualityHourly(
    @SerializedName("time") val time: List<String>?,
    @SerializedName("alder_pollen") val alderPollen: List<Double?>?,
    @SerializedName("birch_pollen") val birchPollen: List<Double?>?,
    @SerializedName("grass_pollen") val grassPollen: List<Double?>?,
    @SerializedName("mugwort_pollen") val mugwortPollen: List<Double?>?,
    @SerializedName("olive_pollen") val olivePollen: List<Double?>?,
    @SerializedName("ragweed_pollen") val ragweedPollen: List<Double?>?
)

interface OpenMeteoAirQualityService {
    @GET("v1/air-quality")
    suspend fun getAirQuality(
        @Query("latitude") latitude: Double,
        @Query("longitude") longitude: Double,
        @Query("current") current: String =
            "european_aqi,pm2_5,pm10,nitrogen_dioxide,ozone,alder_pollen,birch_pollen,grass_pollen,mugwort_pollen,olive_pollen,ragweed_pollen",
        @Query("hourly") hourly: String =
            "alder_pollen,birch_pollen,grass_pollen,mugwort_pollen,olive_pollen,ragweed_pollen",
        @Query("timezone") timezone: String = "auto",
        @Query("forecast_days") forecastDays: Int = 2
    ): AirQualityResponse
}

object OpenMeteoAirQualityClient {
    val api: OpenMeteoAirQualityService by lazy {
        Retrofit.Builder()
            .baseUrl("https://air-quality-api.open-meteo.com/")
            .client(SharedHttpClient.instance)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(OpenMeteoAirQualityService::class.java)
    }
}
