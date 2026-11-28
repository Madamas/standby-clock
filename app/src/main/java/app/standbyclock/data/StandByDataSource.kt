package app.standbyclock.data

import android.content.Context
import app.standbyclock.model.AppSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.flatMapLatest

/** Combines every live source the StandBy screen needs. Collected only while it's visible. */
@OptIn(ExperimentalCoroutinesApi::class)
object StandByDataSource {

    fun flow(ctx: Context, settings: StateFlow<AppSettings>): Flow<StandByData> {
        val calendar = settings
            .distinctUntilChangedBy { it.hiddenCalendarIds to it.showAllDayEvents }
            .flatMapLatest { CalendarSource.flow(ctx, it.hiddenCalendarIds, it.showAllDayEvents) }
        val weather = settings
            .distinctUntilChangedBy { listOf(it.useDeviceLocation, it.cityLat, it.cityLon, it.city) }
            .flatMapLatest { WeatherSource.flow(ctx, it) }
        return combine(
            BatterySource.flow(ctx),
            calendar,
            weather,
            AlarmSource.flow(ctx),
            MediaSource.flow(ctx),
        ) { battery, events, w, alarm, media ->
            StandByData(battery, events, w, alarm, media)
        }
    }
}
