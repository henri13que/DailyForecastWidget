package com.example.wuwidget.cover

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.work.ExistingPeriodicWorkPolicy
import com.example.wuwidget.MainActivity
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.WeatherStorageV2
import com.example.wuwidget.v2.WeatherSyncWorker
import com.example.wuwidget.v2.domain.WeatherViewModel

/** Glanceable forecast sized for the outer display of a flip phone. */
class WeatherCoverActivity : ComponentActivity() {
    private val viewModel: WeatherViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val transparent = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = transparent, navigationBarStyle = transparent)
        WeatherSyncWorker.schedulePeriodic(this, policy = ExistingPeriodicWorkPolicy.KEEP)

        setContent {
            // Null until the saved forecast is read, so another city never flashes on screen.
            val state by remember { WeatherStorageV2.observeState(this) }
                .collectAsState(initial = null as DailyWidgetStateV2?)
            CoverScreen(
                state = state,
                onSelectCity = viewModel::selectCity,
                onRefresh = { WeatherSyncWorker.enqueueImmediate(this) },
                onOpenSettings = { startActivity(Intent(this, MainActivity::class.java)) }
            )
        }
    }

    override fun onStart() {
        super.onStart()
        WeatherSyncWorker.enqueueImmediate(this)
    }
}
