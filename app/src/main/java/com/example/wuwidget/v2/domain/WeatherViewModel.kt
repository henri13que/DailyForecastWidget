package com.example.wuwidget.v2.domain

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.wuwidget.v2.CityItem
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.PressureUnit
import com.example.wuwidget.v2.TempUnit
import com.example.wuwidget.v2.WeatherSyncWorker
import com.example.wuwidget.v2.WidgetTheme
import com.example.wuwidget.v2.WidgetUpdater
import com.example.wuwidget.v2.WindUnit
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class WeatherViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = WeatherRepository(application)

    val uiState: StateFlow<DailyWidgetStateV2> = repository.observeState()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = DailyWidgetStateV2()
        )

    fun setTheme(theme: WidgetTheme) {
        viewModelScope.launch {
            repository.updateState { it.copy(theme = theme) }
            WidgetUpdater.updateAll(getApplication())
        }
    }

    fun setTempUnit(unit: TempUnit) {
        viewModelScope.launch {
            repository.updateState { it.copy(tempUnit = unit) }
            WidgetUpdater.updateAll(getApplication())
        }
    }

    fun setPressureUnit(unit: PressureUnit) {
        viewModelScope.launch {
            repository.updateState { it.copy(pressureUnit = unit) }
            WidgetUpdater.updateAll(getApplication())
        }
    }

    fun setWindUnit(unit: WindUnit) {
        viewModelScope.launch {
            repository.updateState { it.copy(windUnit = unit) }
            WidgetUpdater.updateAll(getApplication())
        }
    }

    fun selectCity(index: Int, city: CityItem) {
        viewModelScope.launch {
            repository.updateState {
                it.copy(
                    selectedCityIndex = index,
                    locationName = city.name,
                    locationTimezone = city.timezone
                )
            }
            WidgetUpdater.updateAll(getApplication())
            WeatherSyncWorker.enqueueImmediate(getApplication())
        }
    }

    fun refreshWeather() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val state = repository.readState()
            WeatherSyncWorker.schedulePeriodic(app, state.updateIntervalMinutes.toLong())
            WeatherSyncWorker.enqueueImmediate(app)
        }
    }
}
