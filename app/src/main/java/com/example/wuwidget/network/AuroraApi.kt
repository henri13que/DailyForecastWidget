package com.example.wuwidget.network

import com.google.gson.annotations.SerializedName
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET

data class OvationAuroraResponse(
    @SerializedName("observation_time") val observationTime: String?,
    @SerializedName("forecast_time") val forecastTime: String?,
    val coordinates: List<List<Double>>?
)

interface AuroraApiService {
    @GET("json/ovation_aurora/latest_ovation_aurora.json")
    suspend fun getAuroraForecast(): OvationAuroraResponse
}

object AuroraClient {
    val api: AuroraApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://services.swpc.noaa.gov/")
            .client(SharedHttpClient.instance)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(AuroraApiService::class.java)
    }
}
