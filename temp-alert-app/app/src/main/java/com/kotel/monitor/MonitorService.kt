package com.kotel.monitor

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Foreground service that polls the Tuya cloud and raises notifications. */
class MonitorService : Service() {
    private lateinit var settings: Settings
    private lateinit var history: History
    private lateinit var thread: HandlerThread
    private lateinit var handler: Handler
    private var wakeLock: PowerManager.WakeLock? = null
    private var client: TuyaClient? = null
    private val logic = AlertLogic()
    private val refuel = RefuelLogic()
    private lateinit var journal: Journal
    /** True while the ringing alarm was caused by a threshold alert (and should stop when it clears). */
    private var logicAlarm = false
    private var failures = 0
    private var cloudAlerted = false

    private val poll = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, settings.intervalSeconds.coerceAtLeast(15) * 1000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        history = History(this)
        journal = Journal(this)
        Notifications.createChannels(this)
        thread = HandlerThread("kotel-monitor").also { it.start() }
        handler = Handler(thread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            settings.monitoring = false
            stopSelf()
            return START_NOT_STICKY
        }
        ServiceCompat.startForeground(
            this, Notifications.ID_ONGOING,
            Notifications.ongoing(this, "Запуск…"),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
        if (wakeLock == null) {
            wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kotel:monitor")
                .also { it.acquire() }
        }
        // (Re)start polling with fresh settings.
        client = null
        logic.reset()
        failures = 0
        cloudAlerted = false
        handler.removeCallbacks(poll)
        handler.post(poll)
        return START_STICKY
    }

    private fun check() {
        val now = System.currentTimeMillis()
        val time = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now))
        try {
            val c = client ?: settings.client().also { client = it }
            val snap = c.getDevice(settings.deviceId)
            val temp = settings.temperatureOf(snap)

            settings.lastTemp = temp?.toFloat() ?: Float.NaN
            settings.lastOnline = snap.online
            settings.lastUpdate = now
            settings.lastError = ""
            failures = 0
            if (cloudAlerted) {
                cloudAlerted = false
                Notifications.cloudRestored(this)
            }

            settings.relayCode(snap)?.let { settings.lastRelay = if (snap.status[it] == true) 1 else 0 }
            if (temp != null && snap.online) history.add(now, temp)

            logic.update(settings.alertConfig(), temp, snap.online, now).forEach {
                // Right after "Я был у котла" a cold boiler and fast heating are expected: stay quiet.
                if (VisitCheck.shouldSilence(it.kind, settings.lastVisitAt, now, settings.visitWaitMinutes)) {
                    return@forEach
                }
                if (it is AlertEvent.Raised) {
                    logicAlarm = true
                    if (!it.repeat) journal.addEvent(now, it.kind)
                }
                Notifications.showEvent(this, settings, it)
            }
            settings.lastRise = logic.lastRise?.toFloat() ?: Float.NaN
            checkVisit(now, if (snap.online) temp else null)
            val active = logic.activeKinds()
            settings.activeAlerts = active.joinToString(",") { it.name }
            // Everything is back to normal: silence the alarm.
            if (active.isEmpty() && logicAlarm) {
                logicAlarm = false
                if (AlarmPlayer.isPlaying) android.os.Handler(mainLooper).post { AlarmPlayer.stop(this) }
            }
            if (temp != null && snap.online) checkRefuel(now, temp)
            checkReport(now)
            checkMaintenance(this, settings, now)
            updateOutdoor(now)
            KotelWidget.updateAll(this)

            val state = if (snap.online) Notifications.fmt(temp) else "не в сети (${Notifications.fmt(temp)})"
            Notifications.updateOngoing(this, "$state · $time")
        } catch (e: Exception) {
            failures++
            val msg = e.message ?: e.javaClass.simpleName
            settings.lastError = msg
            val limit = settings.cloudFailAlertAfter
            if (limit > 0 && failures >= limit && !cloudAlerted) {
                cloudAlerted = true
                Notifications.cloudFailure(this, msg)
            }
            Notifications.updateOngoing(this, "Ошибка: $msg · $time")
            KotelWidget.updateAll(this)
        }
    }

    /** Follows up a "Я был у котла" press: alarm if the temperature did not rise in time. */
    private fun checkVisit(now: Long, temp: Double?) {
        val start = settings.visitTime
        if (start == 0L) return
        val base = settings.visitTemp.toDouble()
        if (base.isNaN()) { settings.cancelVisit(); return }
        var max = settings.visitMax.toDouble().takeUnless { it.isNaN() } ?: base
        if (temp != null && temp > max) {
            max = temp
            settings.visitMax = temp.toFloat()
        }
        when (VisitCheck.evaluate(start, base, max, now, settings.visitWaitMinutes, settings.visitRiseDelta)) {
            VisitCheck.Result.PENDING -> {}
            VisitCheck.Result.ROSE -> {
                settings.visitTime = 0
                settings.visitResult = "ROSE"
            }
            VisitCheck.Result.FAILED -> {
                settings.visitTime = 0
                settings.visitResult = "FAILED"
                journal.addEvent(now, AlertKind.NO_RISE)
                Notifications.showEvent(this, settings, AlertEvent.Raised(AlertKind.NO_RISE, temp, repeat = false))
            }
        }
    }

    /** "Пора подбросить дрова": warn once per burn when the cooling forecast reaches the target soon. */
    private fun checkRefuel(now: Long, temp: Double) {
        if (!settings.refuelEnabled || settings.inVisitGrace(now)) return
        val pts = history.load(now - 25 * 60_000L)
        val rate = Forecast.rate(pts.map { it.time }, pts.map { it.temp }, now)
        if (refuel.update(temp, rate, settings.refuelTemp, settings.refuelLeadMinutes)) {
            Notifications.refuel(this, settings, temp, Forecast.minutesTo(temp, settings.refuelTemp, rate))
        }
    }

    /** Outdoor temperature every 30 minutes (for the weather-adjusted fuel comparison). */
    private fun updateOutdoor(now: Long) {
        if (!settings.hasLocation() || now - settings.lastOutdoorAt < 30 * 60_000L) return
        settings.lastOutdoorAt = now // don't retry every poll on failure
        try {
            val t = Weather.currentTemp(settings.lat, settings.lon)
            settings.lastOutdoor = t.toFloat()
            History.outdoor(this).add(now, t)
        } catch (_: Exception) {
        }
    }

    /** Morning summary of the last 24 hours, once a day after the chosen hour. */
    private fun checkReport(now: Long) {
        if (!settings.reportEnabled) return
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
        if (cal.get(java.util.Calendar.HOUR_OF_DAY) < settings.reportHour) return
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        if (settings.lastReportDay == day) return
        val first = settings.lastReportDay.isEmpty()
        settings.lastReportDay = day
        if (first) return // just installed: no full day of data yet
        val since = now - 24 * 3600_000L
        val alerts = journal.events(since).groupingBy { it.kind }.eachCount()
        val text = Report.build(history.load(since).map { it.temp }, journal.visits(since).size, alerts)
        val book = settings.fuel()
        val burned = book.burns.filter { it.time >= since }
        val fuelLine = if (burned.isEmpty()) "" else
            "\nСожгли: ${FuelUi.num(burned.sumOf { it.units })} шт. на ${FuelUi.lei(book.burnedMoneySince(since))}" +
                (book.daysLeft(now)?.let { " · топлива хватит ${FuelUi.days(it)}" } ?: "")
        Notifications.report(this, text + fuelLine)
    }

    override fun onDestroy() {
        handler.removeCallbacks(poll)
        thread.quitSafely()
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        settings.activeAlerts = ""
        KotelWidget.updateAll(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val ACTION_STOP = "stop"

        fun start(ctx: Context) {
            Settings(ctx).monitoring = true
            ContextCompat.startForegroundService(ctx, Intent(ctx, MonitorService::class.java))
        }

        fun stop(ctx: Context) {
            Settings(ctx).monitoring = false
            ctx.stopService(Intent(ctx, MonitorService::class.java))
        }
    }
}

/** Reminds about ash / cleaning once per cycle when due. */
fun checkMaintenance(ctx: android.content.Context, s: Settings, now: Long) {
    val book = s.fuel()
    for (task in s.maintTasks()) {
        val st = Maintenance.status(task, book, now)
        if (st.due && !s.maintNotified(task)) {
            s.setMaintNotified(task)
            Notifications.maintenance(ctx, st)
        }
    }
}
