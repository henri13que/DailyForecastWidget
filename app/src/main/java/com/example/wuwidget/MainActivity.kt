package com.example.wuwidget

import android.Manifest
import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.work.WorkManager
import com.example.wuwidget.network.LocationSearchResult
import com.example.wuwidget.network.WuClient
import com.example.wuwidget.network.getSettlementName
import com.example.wuwidget.network.toSearchResults
import com.example.wuwidget.v2.CityItem
import com.example.wuwidget.v2.DailyWidgetStateV2
import com.example.wuwidget.v2.PressureUnit
import com.example.wuwidget.v2.TempUnit
import com.example.wuwidget.v2.WeatherNotificationManager
import com.example.wuwidget.v2.WeatherStorageV2
import com.example.wuwidget.v2.WeatherSyncWorker
import com.example.wuwidget.v2.WidgetPreviewManager
import com.example.wuwidget.v2.WidgetTheme
import com.example.wuwidget.v2.WidgetUpdater
import com.example.wuwidget.v2.WindUnit
import com.example.wuwidget.v2.WuCompactWidget
import com.example.wuwidget.v2.WuCompactWidgetReceiver
import com.example.wuwidget.v2.WuExpandedWidget
import com.example.wuwidget.v2.WuExpandedWidgetReceiver
import com.example.wuwidget.v2.WuGlanceWidget
import com.example.wuwidget.v2.WuWidgetReceiverV2
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

const val EXTRA_WIDGET_REQUEST_GPS = "com.example.wuwidget.extra.REQUEST_GPS"

class MainActivity : ComponentActivity() {
    private val gpsTriggerNonce = mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_WIDGET_REQUEST_GPS, false)) {
            intent.removeExtra(EXTRA_WIDGET_REQUEST_GPS)
            gpsTriggerNonce.intValue += 1
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Support Android launcher widget reconfiguration (android:widgetFeatures="reconfigurable|configuration_optional").
        val configWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (configWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            setResult(
                RESULT_OK,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, configWidgetId)
            )
        }

        val workManager = WorkManager.getInstance(this)
        workManager.cancelUniqueWork("wu_daily_now")
        workManager.cancelUniqueWork("wu_daily_periodic")
        workManager.cancelUniqueWork("wu_daily_now_v3")
        workManager.cancelUniqueWork("wu_daily_periodic_v3")
        workManager.cancelUniqueWork("wu_daily_now_v4")
        workManager.cancelUniqueWork("wu_daily_periodic_v4")
        workManager.cancelUniqueWork("wu_daily_now_v5")
        workManager.cancelUniqueWork("wu_daily_periodic_v5")
        enableEdgeToEdge()

        setContent {
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val stateFlow = remember { WeatherStorageV2.observeState(this@MainActivity) }
            val storedState by stateFlow.collectAsState(initial = DailyWidgetStateV2())

            fun updateDisplay(
                refreshWidgets: Boolean = false,
                transform: (DailyWidgetStateV2) -> DailyWidgetStateV2
            ) {
                scope.launch {
                    val updated = WeatherStorageV2.updateState(context, transform)
                    WeatherNotificationManager.updateLiveStatus(context, updated)
                    if (refreshWidgets) WidgetUpdater.updateAll(context)
                }
            }

            var searchQuery by remember { mutableStateOf("") }
            var isSearching by remember { mutableStateOf(false) }
            var searchResults by remember { mutableStateOf<List<LocationSearchResult>>(emptyList()) }
            var searchError by remember { mutableStateOf("") }

            var isLocating by remember { mutableStateOf(false) }

            var geocode by remember(storedState.activeCity.geocode) { mutableStateOf(storedState.activeCity.geocode) }
            var apiKey by remember { mutableStateOf("") }
            var initialized by remember { mutableStateOf(false) }
            var localHint by remember { mutableStateOf("") }

            LaunchedEffect(Unit) {
                val initial = WeatherStorageV2.readState(this@MainActivity)
                geocode = initial.activeCity.geocode
                apiKey = initial.apiKeyOverride
                initialized = true
                WidgetPreviewManager.refreshPreviewsIfNeeded(this@MainActivity)
            }

            val hasBuildKey = BuildConfig.WU_API_KEY.isNotBlank()
            val hasEffectiveKey = apiKey.isNotBlank() || hasBuildKey
            val effectiveKey = apiKey.ifBlank { BuildConfig.WU_API_KEY }.trim()

            suspend fun updateLocation(transform: (DailyWidgetStateV2) -> DailyWidgetStateV2) {
                val updated = WeatherStorageV2.updateState(context, transform)
                geocode = updated.activeCity.geocode
                WeatherNotificationManager.updateLiveStatus(context, updated)
                WidgetUpdater.updateAll(context)
                WeatherSyncWorker.enqueueImmediate(context)
            }

            @SuppressLint("MissingPermission")
            fun fetchGpsLocation() {
                val isEnNow = storedState.appLanguage == "en"
                val requestedCity = storedState.activeCity.geocode
                scope.launch {
                    isLocating = true
                    localHint = if (isEnNow) "Determining location..." else "Определяем геопозицию..."
                    try {
                        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                        val bestLoc: Location? = resolveFreshLocation(context, locationManager)

                        if (bestLoc != null) {
                            val newGeo = String.format(Locale.US, "%.2f,%.2f", bestLoc.latitude, bestLoc.longitude)

                            var placeName = ""
                            if (effectiveKey.isNotBlank()) {
                                try {
                                    val pointResp = WuClient.api.getLocationPoint(
                                        geocode = newGeo,
                                        apiKey = effectiveKey,
                                        language = if (isEnNow) "en-US" else "ru-RU"
                                    )
                                    placeName = pointResp.getSettlementName() ?: ""
                                } catch (_: Exception) {}
                            }

                            updateLocation { current ->
                                if (current.activeCity.geocode != requestedCity) return@updateLocation current
                                val updatedCities = current.cities.toMutableList()
                                val selectedIdx = current.selectedCityIndex.coerceIn(0, (updatedCities.size - 1).coerceAtLeast(0))
                                val cityName = placeName.ifBlank { "GPS (${newGeo})" }
                                if (updatedCities.isNotEmpty()) {
                                    updatedCities[selectedIdx] = CityItem(cityName, newGeo, "")
                                } else {
                                    updatedCities.add(CityItem(cityName, newGeo, ""))
                                }
                                current.copy(
                                    cities = updatedCities,
                                    locationName = cityName,
                                    locationTimezone = "",
                                    apiKeyOverride = apiKey.trim(),
                                    lastError = ""
                                )
                            }

                            WeatherSyncWorker.schedulePeriodic(this@MainActivity, storedState.updateIntervalMinutes.toLong())

                            localHint = if (isEnNow) "Location determined: ${placeName.ifBlank { newGeo }}. Updating forecast." else "Геолокация определена: ${placeName.ifBlank { newGeo }}. Обновляем прогноз."
                        } else {
                            localHint = if (isEnNow) "Could not determine location. Check GPS in settings." else "Не удалось получить геопозицию. Проверьте, включен ли GPS в настройках."
                        }
                    } catch (e: Exception) {
                        localHint = if (isEnNow) "Location error: ${e.localizedMessage ?: e.message}" else "Ошибка геолокации: ${e.localizedMessage ?: e.message}"
                    } finally {
                        isLocating = false
                    }
                }
            }

            val locationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { permissions ->
                val fineGranted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true
                val coarseGranted = permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                if (fineGranted || coarseGranted) {
                    fetchGpsLocation()
                } else {
                    localHint = if (storedState.appLanguage == "en") "Location permission not granted." else "Разрешение на доступ к геопозиции не предоставлено."
                }
            }

            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { _ -> }

            var canPostPromoted by remember {
                mutableStateOf(WeatherNotificationManager.canPostPromotedNotifications(context))
            }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        canPostPromoted = WeatherNotificationManager.canPostPromotedNotifications(context)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            fun requestGpsWithPermission() {
                val hasFine = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_FINE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                val hasCoarse = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                ) == PackageManager.PERMISSION_GRANTED
                if (hasFine || hasCoarse) {
                    fetchGpsLocation()
                } else {
                    locationPermissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            }

            LaunchedEffect(Unit) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                if (intent.getBooleanExtra(EXTRA_WIDGET_REQUEST_GPS, false)) {
                    intent.removeExtra(EXTRA_WIDGET_REQUEST_GPS)
                    requestGpsWithPermission()
                }
            }

            val gpsNonce by gpsTriggerNonce
            LaunchedEffect(gpsNonce) {
                if (gpsNonce > 0) {
                    requestGpsWithPermission()
                }
            }

            val isDarkSystem = isSystemInDarkTheme()
            val useDarkTheme = when (storedState.theme) {
                WidgetTheme.LIGHT -> false
                WidgetTheme.DARK, WidgetTheme.TRANSPARENT -> true
                WidgetTheme.MATERIAL_YOU -> isDarkSystem
            }
            val colorScheme = when {
                storedState.theme == WidgetTheme.MATERIAL_YOU && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    if (isDarkSystem) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                }
                useDarkTheme -> darkColorScheme(
                    primary = Color(0xFF38BDF8),
                    onPrimary = Color(0xFF082F49),
                    primaryContainer = Color(0xFF172554),
                    onPrimaryContainer = Color(0xFFE0F2FE),
                    secondary = Color(0xFF7DD3FC),
                    onSecondary = Color(0xFF0C4A6E),
                    secondaryContainer = Color(0xFF1E293B),
                    onSecondaryContainer = Color(0xFFE2E8F0),
                    tertiary = Color(0xFF2DD4BF),
                    onTertiary = Color(0xFF042F2E),
                    tertiaryContainer = Color(0xFF134E4A),
                    onTertiaryContainer = Color(0xFFCCFBF1),
                    background = Color(0xFF0B1120),
                    onBackground = Color(0xFFF1F5F9),
                    surface = Color(0xFF0F172A),
                    onSurface = Color(0xFFF1F5F9),
                    surfaceVariant = Color(0xFF1E293B),
                    onSurfaceVariant = Color(0xFFCBD5E1),
                    outline = Color(0xFF475569)
                )
                else -> lightColorScheme(
                    primary = Color(0xFF0369A1),
                    onPrimary = Color(0xFFFFFFFF),
                    primaryContainer = Color(0xFFE0F2FE),
                    onPrimaryContainer = Color(0xFF0C4A6E),
                    secondary = Color(0xFF0284C7),
                    onSecondary = Color(0xFFFFFFFF),
                    secondaryContainer = Color(0xFFEFF6FF),
                    onSecondaryContainer = Color(0xFF1E3A5F),
                    tertiary = Color(0xFF0F766E),
                    onTertiary = Color(0xFFFFFFFF),
                    tertiaryContainer = Color(0xFFE6F4F1),
                    onTertiaryContainer = Color(0xFF134E4A),
                    background = Color(0xFFF8FAFC),
                    onBackground = Color(0xFF0F172A),
                    surface = Color(0xFFFFFFFF),
                    onSurface = Color(0xFF0F172A),
                    surfaceVariant = Color(0xFFF1F5F9),
                    onSurfaceVariant = Color(0xFF334155),
                    outline = Color(0xFFCBD5E1)
                )
            }

            val view = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDarkTheme
                controller.isAppearanceLightNavigationBars = !useDarkTheme
            }

            MaterialTheme(colorScheme = colorScheme) {
                val isEn = storedState.appLanguage == "en"

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .verticalScroll(rememberScrollState())
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Daily Forecast",
                                style = MaterialTheme.typography.headlineSmall
                            )
                            Badge(containerColor = MaterialTheme.colorScheme.primary) {
                                Text("v${BuildConfig.VERSION_NAME}", modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }

                        if (storedState.lastError.isNotBlank()) {
                            Text(storedState.lastError, color = MaterialTheme.colorScheme.error)
                        }

                        if (initialized) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = if (isEn) "Weather Digest" else "Умный погодный дайджест",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = storedState.dailySummary().ifBlank {
                                            if (isEn) "Refresh the weather to see today’s forecast."
                                            else "Обновите данные погоды, чтобы увидеть прогноз на сегодня."
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }

                        Text(
                            text = if (isEn) "App Language / Язык интерфейса:" else "Язык интерфейса / App Language:",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val isRuSelected = !isEn
                            if (isRuSelected) {
                                Button(onClick = {}, modifier = Modifier.weight(1f)) { Text("Русский 🇷🇺") }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val newState = WeatherStorageV2.updateState(this@MainActivity) { current ->
                                                current.copy(appLanguage = "ru", alertMessage = "", lastError = "", isLoading = false)
                                            }
                                            WeatherNotificationManager.updateLiveStatus(context, newState)
                                            WidgetUpdater.updateAll(this@MainActivity)
                                            WeatherSyncWorker.schedulePeriodic(this@MainActivity, newState.updateIntervalMinutes.toLong())
                                            WeatherSyncWorker.enqueueImmediate(this@MainActivity)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Русский 🇷🇺") }
                            }

                            if (isEn) {
                                Button(onClick = {}, modifier = Modifier.weight(1f)) { Text("English 🇬🇧") }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val newState = WeatherStorageV2.updateState(this@MainActivity) { current ->
                                                current.copy(appLanguage = "en", alertMessage = "", lastError = "", isLoading = false)
                                            }
                                            WeatherNotificationManager.updateLiveStatus(context, newState)
                                            WidgetUpdater.updateAll(this@MainActivity)
                                            WeatherSyncWorker.schedulePeriodic(this@MainActivity, newState.updateIntervalMinutes.toLong())
                                            WeatherSyncWorker.enqueueImmediate(this@MainActivity)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("English 🇬🇧") }
                            }
                        }

                        HorizontalDivider()

                        // Live Status Notification Settings Card
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (isEn) "🔔 Live Status Notification (Status Bar)" else "🔔 Уведомление в шторке (Live Status)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(text = if (isEn) "Enable Live Status" else "Включить статус в шторке", style = MaterialTheme.typography.bodyMedium)
                                    Switch(
                                        checked = storedState.liveStatusEnabled,
                                        onCheckedChange = { enabled ->
                                            scope.launch {
                                                val updated = WeatherStorageV2.updateState(context) { it.copy(liveStatusEnabled = enabled) }
                                                WeatherNotificationManager.updateLiveStatus(context, updated)
                                                if (enabled) WeatherSyncWorker.enqueueImmediate(context)
                                            }
                                        }
                                    )
                                }

                                if (storedState.liveStatusEnabled) {
                                    Text(text = if (isEn) "Displayed Indicators:" else "Отображаемые показатели:", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = storedState.liveStatusShowApparentTemp,
                                            onClick = {
                                                updateDisplay { it.copy(liveStatusShowApparentTemp = !it.liveStatusShowApparentTemp) }
                                            },
                                            label = { Text(if (isEn) "Feels like" else "Ощущается") }
                                        )
                                        FilterChip(
                                            selected = storedState.liveStatusShowPressure,
                                            onClick = {
                                                updateDisplay { it.copy(liveStatusShowPressure = !it.liveStatusShowPressure) }
                                            },
                                            label = { Text(if (isEn) "Pressure" else "Давление") }
                                        )
                                        FilterChip(
                                            selected = storedState.liveStatusShowHumidity,
                                            onClick = {
                                                updateDisplay { it.copy(liveStatusShowHumidity = !it.liveStatusShowHumidity) }
                                            },
                                            label = { Text(if (isEn) "Humidity" else "Влажность") }
                                        )
                                    }
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        FilterChip(
                                            selected = storedState.liveStatusShowUv,
                                            onClick = {
                                                updateDisplay { it.copy(liveStatusShowUv = !it.liveStatusShowUv) }
                                            },
                                            label = { Text("UV") }
                                        )
                                        FilterChip(
                                            selected = storedState.liveStatusShowWind,
                                            onClick = {
                                                updateDisplay { it.copy(liveStatusShowWind = !it.liveStatusShowWind) }
                                            },
                                            label = { Text(if (isEn) "Wind" else "Ветер") }
                                        )
                                    }

                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                                        HorizontalDivider()
                                        val isAndroid17 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
                                        val promoStatusText = if (canPostPromoted) {
                                            if (isAndroid17) {
                                                if (isEn) "✅ Live Updates & Android 17 MetricStyle active" else "✅ Live Updates и Android 17 MetricStyle активны"
                                            } else {
                                                if (isEn) "✅ Live Updates (status chip) active" else "✅ Live Updates (чип в статус-баре) активны"
                                            }
                                        } else {
                                            if (isEn) "⚠️ Enable Live Updates in system settings to show temperature chip in status bar & AOD"
                                            else "⚠️ Включите Live Updates в настройках системы для чипа температуры в статус-баре и на экране блокировки"
                                        }
                                        Text(
                                            text = promoStatusText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onTertiaryContainer
                                        )
                                        if (!canPostPromoted) {
                                            OutlinedButton(
                                                onClick = {
                                                    try {
                                                        startActivity(WeatherNotificationManager.createPromotionSettingsIntent(context))
                                                    } catch (_: Exception) {
                                                    }
                                                },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(if (isEn) "Open Live Updates Settings" else "Открыть настройки Live Updates")
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val canPinWidgets = remember {
                            AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported
                        }
                        if (canPinWidgets) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        text = if (isEn) "📌 Add Widget to Home Screen" else "📌 Закрепить виджет на главном экране",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    WidgetPreviewManager.requestPin(
                                                        context,
                                                        WuCompactWidgetReceiver::class.java,
                                                        WuCompactWidget(),
                                                        WidgetPreviewManager.COMPACT_PREVIEW_SIZE
                                                    )
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 4.dp)
                                        ) { Text(if (isEn) "2×1 / 4×1" else "Компакт", style = MaterialTheme.typography.bodySmall) }

                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    WidgetPreviewManager.requestPin(
                                                        context,
                                                        WuWidgetReceiverV2::class.java,
                                                        WuGlanceWidget(),
                                                        WidgetPreviewManager.STANDARD_PREVIEW_SIZE
                                                    )
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 4.dp)
                                        ) { Text(if (isEn) "4×2 Chart" else "4×2 График", style = MaterialTheme.typography.bodySmall) }

                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    WidgetPreviewManager.requestPin(
                                                        context,
                                                        WuExpandedWidgetReceiver::class.java,
                                                        WuExpandedWidget(),
                                                        WidgetPreviewManager.EXPANDED_PREVIEW_SIZE
                                                    )
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 4.dp)
                                        ) { Text(if (isEn) "4×3 Air" else "4×3 Воздух", style = MaterialTheme.typography.bodySmall) }
                                    }
                                }
                            }
                        }

                        HorizontalDivider()

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(
                                    text = if (isEn) "⚙️ Constructor Widget Settings (Themes, Units, Cities)" else "⚙️ Настройки виджета-конструктора (Темы, Единицы, Города)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )

                                Text(text = if (isEn) "Widget Theme:" else "Тема виджета:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    WidgetTheme.entries.forEach { theme ->
                                        val selected = storedState.theme == theme
                                        if (selected) {
                                            Button(onClick = {}, modifier = Modifier.weight(1f), contentPadding = PaddingValues(2.dp)) {
                                                Text(theme.name, style = MaterialTheme.typography.bodySmall)
                                            }
                                        } else {
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        WeatherStorageV2.updateState(this@MainActivity) { it.copy(theme = theme) }
                                                        WidgetUpdater.updateAll(this@MainActivity)
                                                        WidgetPreviewManager.refreshPreviewsIfNeeded(this@MainActivity, force = true)
                                                    }
                                                },
                                                modifier = Modifier.weight(1f),
                                                contentPadding = PaddingValues(2.dp)
                                            ) {
                                                Text(theme.name, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }

                                Text(text = if (isEn) "Temperature Unit:" else "Единицы температуры:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TempUnit.entries.forEach { unit ->
                                        val selected = storedState.tempUnit == unit
                                        if (selected) {
                                            Button(onClick = {}, modifier = Modifier.weight(1f)) { Text(unit.name, style = MaterialTheme.typography.bodySmall) }
                                        } else {
                                            OutlinedButton(onClick = {
                                                updateDisplay(refreshWidgets = true) { it.copy(tempUnit = unit) }
                                            }, modifier = Modifier.weight(1f)) { Text(unit.name, style = MaterialTheme.typography.bodySmall) }
                                        }
                                    }
                                }

                                Text(text = if (isEn) "Pressure Unit:" else "Единицы давления:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    PressureUnit.entries.forEach { unit ->
                                        val selected = storedState.pressureUnit == unit
                                        if (selected) {
                                            Button(onClick = {}, modifier = Modifier.weight(1f)) { Text(unit.name, style = MaterialTheme.typography.bodySmall) }
                                        } else {
                                            OutlinedButton(onClick = {
                                                updateDisplay(refreshWidgets = true) { it.copy(pressureUnit = unit) }
                                            }, modifier = Modifier.weight(1f)) { Text(unit.name, style = MaterialTheme.typography.bodySmall) }
                                        }
                                    }
                                }

                                Text(text = if (isEn) "Wind Speed Unit:" else "Единицы ветра:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    WindUnit.entries.forEach { unit ->
                                        val selected = storedState.windUnit == unit
                                        if (selected) {
                                            Button(onClick = {}, modifier = Modifier.weight(1f)) { Text(unit.name, style = MaterialTheme.typography.bodySmall) }
                                        } else {
                                            OutlinedButton(onClick = {
                                                updateDisplay(refreshWidgets = true) { it.copy(windUnit = unit) }
                                            }, modifier = Modifier.weight(1f)) { Text(unit.name, style = MaterialTheme.typography.bodySmall) }
                                        }
                                    }
                                }

                                HorizontalDivider()

                                Text(text = if (isEn) "Favorite Cities:" else "Избранные города:", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                                storedState.cities.forEachIndexed { index, city ->
                                    val isSelected = storedState.selectedCityIndex == index
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${if (isSelected) "📍 " else "⚪ "} ${city.name}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            if (!isSelected) {
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        updateLocation {
                                                            it.copy(
                                                                selectedCityIndex = index,
                                                                locationName = city.name,
                                                                locationTimezone = city.timezone
                                                            )
                                                        }
                                                    }
                                                }) { Text(if (isEn) "Select" else "Выбрать", style = MaterialTheme.typography.bodySmall) }
                                            }
                                            if (storedState.cities.size > 1) {
                                                TextButton(onClick = {
                                                    scope.launch {
                                                        updateLocation { it.removeCity(index) }
                                                    }
                                                }) { Text(if (isEn) "Del" else "Удал.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                                            }
                                        }
                                    }
                                }

                                Button(
                                    onClick = {
                                        scope.launch {
                                            updateLocation { current ->
                                                val newCity = CityItem(geocode.trim(), geocode.trim())
                                                if (current.cities.any { it.geocode == newCity.geocode }) current else current.copy(
                                                    cities = current.cities + newCity,
                                                    selectedCityIndex = current.cities.size
                                                )
                                            }
                                        }
                                    },
                                    enabled = initialized && isValidGeocode(geocode) &&
                                        storedState.cities.none { it.geocode == geocode.trim() },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (isEn) "+ Add current location to cities" else "+ Добавить текущую локацию в города") }
                            }
                        }

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(text = if (isEn) "Active City Location" else "Активный город / локация", style = MaterialTheme.typography.titleMedium)
                                Text(text = if (isEn) "Settlement: ${storedState.locationName.ifBlank { "Not set" }}" else "Населенный пункт: ${storedState.locationName.ifBlank { "Не определен" }}", style = MaterialTheme.typography.bodyLarge)
                                Text(text = if (isEn) "Coordinates: ${storedState.activeCity.geocode}" else "Координаты: ${storedState.activeCity.geocode}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }

                        Button(
                            onClick = {
                                val cleanKey = apiKey.trim()
                                scope.launch {
                                    WeatherStorageV2.updateState(this@MainActivity) { current ->
                                        current.copy(apiKeyOverride = cleanKey, lastError = "")
                                    }
                                    WeatherSyncWorker.schedulePeriodic(this@MainActivity, storedState.updateIntervalMinutes.toLong())
                                    WeatherSyncWorker.enqueueImmediate(this@MainActivity)
                                    localHint = if (isEn) "Refreshed weather data & notifications" else "Запущено обновление данных погоды и уведомлений"
                                }
                            },
                            enabled = initialized && !storedState.isLoading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (storedState.isLoading) (if (isEn) "Updating weather..." else "Обновление погоды...")
                                else (if (isEn) "↻ Refresh weather data & notifications" else "↻ Обновить данные погоды и уведомления")
                            )
                        }

                        HorizontalDivider()

                        Text(text = if (isEn) "Search location by name" else "Поиск локации по названию", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                label = { Text(if (isEn) "City / Settlement" else "Город / населенный пункт") },
                                placeholder = { Text(if (isEn) "e.g. London, New York" else "Например: Москва, Санкт-Петербург") },
                                singleLine = true,
                                enabled = initialized && !isSearching,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                    val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                                    if (hasFine || hasCoarse) fetchGpsLocation()
                                    else locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                },
                                enabled = initialized && !isLocating,
                                modifier = Modifier.size(48.dp),
                                contentPadding = PaddingValues(0.dp),
                                shape = MaterialTheme.shapes.small,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                            ) {
                                if (isLocating) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onTertiary)
                                } else {
                                    Text("⌖", style = MaterialTheme.typography.titleLarge)
                                }
                            }
                            Button(
                                onClick = {
                                    val query = searchQuery.trim()
                                    if (query.isBlank()) {
                                        searchError = if (isEn) "Enter city name to search" else "Введите название города для поиска"
                                        return@Button
                                    }
                                    if (!hasEffectiveKey) {
                                        searchError = if (isEn) "Provide WU API Key to search" else "Укажите API Key для выполнения поиска"
                                        return@Button
                                    }
                                    scope.launch {
                                        isSearching = true
                                        searchError = ""
                                        searchResults = emptyList()
                                        try {
                                            val response = WuClient.api.searchLocation(query = query, apiKey = effectiveKey, language = if (isEn) "en-US" else "ru-RU")
                                            val results = response.toSearchResults()
                                            if (results.isEmpty()) searchError = if (isEn) "Nothing found for \"$query\"" else "Ничего не найдено по запросу \"$query\""
                                            else searchResults = results
                                        } catch (e: Exception) {
                                            searchError = if (isEn) "Search error: ${e.localizedMessage ?: e.message}" else "Ошибка поиска: ${e.localizedMessage ?: e.message}"
                                        } finally {
                                            isSearching = false
                                        }
                                    }
                                },
                                enabled = initialized && !isSearching && searchQuery.isNotBlank()
                            ) {
                                if (isSearching) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                } else {
                                    Text(if (isEn) "Search" else "Найти")
                                }
                            }
                        }

                        if (searchError.isNotEmpty()) {
                            Text(text = searchError, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }

                        if (searchResults.isNotEmpty()) {
                            Text(text = if (isEn) "Search results (tap to select):" else "Результаты поиска (нажмите для выбора):", style = MaterialTheme.typography.bodySmall)
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                searchResults.forEach { item ->
                                    Card(
                                        modifier = Modifier.fillMaxWidth().clickable {
                                            searchResults = emptyList()
                                            searchQuery = ""
                                            searchError = ""
                                            scope.launch {
                                                updateLocation { current ->
                                                    val updatedCities = current.cities.toMutableList()
                                                    val newCity = CityItem(item.name, item.geocode, "")
                                                    val existingIdx = updatedCities.indexOfFirst { it.geocode == item.geocode }
                                                    val selIdx = if (existingIdx != -1) existingIdx else {
                                                        updatedCities.add(newCity)
                                                        updatedCities.size - 1
                                                    }
                                                    current.copy(
                                                        cities = updatedCities,
                                                        selectedCityIndex = selIdx,
                                                        locationName = item.name,
                                                        locationTimezone = updatedCities[selIdx].timezone,
                                                        apiKeyOverride = apiKey.trim(),
                                                        lastError = ""
                                                    )
                                                }
                                                localHint = if (isEn) "Location selected: ${item.name}." else "Локация выбрана: ${item.name}."
                                            }
                                        },
                                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                                    ) {
                                        Column(modifier = Modifier.padding(12.dp)) {
                                            Text(text = item.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                            Text(text = "${item.fullAddress} (${item.geocode})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f))
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider()

                        OutlinedTextField(
                            value = geocode,
                            onValueChange = { geocode = it; localHint = "" },
                            label = { Text(if (isEn) "Coordinates (lat,lon)" else "Координаты (широта,долгота)") },
                            placeholder = { Text("59.93,30.31") },
                            singleLine = true,
                            enabled = initialized,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = apiKey,
                            visualTransformation = PasswordVisualTransformation(),
                            onValueChange = { apiKey = it; localHint = "" },
                            label = { Text(if (hasBuildKey) (if (isEn) "WU API Key (optional)" else "WU API Key (необязательно)") else (if (isEn) "WU API Key" else "WU API Key")) },
                            singleLine = true,
                            enabled = initialized,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Button(
                            onClick = {
                                val cleanGeo = geocode.trim()
                                val cleanKey = apiKey.trim()
                                if (!isValidGeocode(cleanGeo)) {
                                    localHint = if (isEn) "Enter coordinates in lat,lon format" else "Введите координаты в формате lat,lon"
                                    return@Button
                                }
                                scope.launch {
                                    updateLocation { current ->
                                        val updatedCities = current.cities.toMutableList()
                                        val selIdx = current.selectedCityIndex.coerceIn(0, (updatedCities.size - 1).coerceAtLeast(0))
                                        if (updatedCities.isNotEmpty()) {
                                            val existingCity = updatedCities[selIdx]
                                            val geoChanged = existingCity.geocode != cleanGeo
                                            if (geoChanged) updatedCities[selIdx] = CityItem(cleanGeo, cleanGeo)
                                        }
                                        current.copy(
                                            cities = updatedCities,
                                            locationTimezone = updatedCities.getOrNull(selIdx)?.timezone ?: "",
                                            apiKeyOverride = cleanKey,
                                            lastError = ""
                                        )
                                    }
                                    WeatherSyncWorker.schedulePeriodic(this@MainActivity, storedState.updateIntervalMinutes.toLong())
                                    localHint = if (isEn) "Coordinates saved." else "Координаты сохранены."
                                }
                            },
                            enabled = initialized && !storedState.isLoading,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (isEn) "Save coordinates" else "Сохранить координаты") }

                        if (localHint.isNotEmpty()) {
                            Text(text = localHint, style = MaterialTheme.typography.bodyMedium)
                        }

                        HorizontalDivider()

                        Text(text = if (isEn) "Widget background update frequency:" else "Частота фонового обновления виджета:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val intervals = if (isEn) listOf(15 to "15 min", 60 to "1 hour", 300 to "5 hours", 720 to "12 hours") else listOf(15 to "15 мин", 60 to "1 час", 300 to "5 часов", 720 to "12 часов")
                            intervals.forEach { (mins, label) ->
                                val selected = storedState.updateIntervalMinutes == mins
                                if (selected) {
                                    Button(onClick = {}, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) {
                                        Text(label, style = MaterialTheme.typography.bodySmall)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                val newState = WeatherStorageV2.updateState(this@MainActivity) { current -> current.copy(updateIntervalMinutes = mins) }
                                                WeatherSyncWorker.schedulePeriodic(this@MainActivity, newState.updateIntervalMinutes.toLong())
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 2.dp)
                                    ) { Text(label, style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun resolveFreshLocation(
        context: Context,
        locationManager: LocationManager?
    ): Location? {
        if (locationManager == null) return null

        val provider = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                locationManager.isProviderEnabled(LocationManager.FUSED_PROVIDER) -> LocationManager.FUSED_PROVIDER
            locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && provider != null) {
            val fresh = withTimeoutOrNull(6_000L) {
                suspendCancellableCoroutine<Location?> { cont ->
                    val signal = CancellationSignal()
                    cont.invokeOnCancellation { signal.cancel() }
                    try {
                        locationManager.getCurrentLocation(
                            provider,
                            signal,
                            ContextCompat.getMainExecutor(context)
                        ) { loc ->
                            if (cont.isActive) cont.resume(loc)
                        }
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
            if (fresh != null) return fresh
        }

        val lastGps = runCatching { locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()
        val lastNet = runCatching { locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
        return when {
            lastGps != null && lastNet != null -> if (lastGps.time > lastNet.time) lastGps else lastNet
            lastGps != null -> lastGps
            else -> lastNet
        }
    }

    private fun isValidGeocode(geocode: String): Boolean {
        val parts = geocode.split(",")
        if (parts.size != 2) return false
        val lat = parts[0].trim().toDoubleOrNull() ?: return false
        val lon = parts[1].trim().toDoubleOrNull() ?: return false
        return lat in -90.0..90.0 && lon in -180.0..180.0
    }
}
