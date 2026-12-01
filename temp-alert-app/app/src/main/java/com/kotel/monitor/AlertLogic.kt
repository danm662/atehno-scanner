package com.kotel.monitor

enum class AlertKind { HIGH, LOW, OFFLINE, RISING, NO_RISE }

data class AlertConfig(
    val highEnabled: Boolean,
    val high: Double,
    val lowEnabled: Boolean,
    val low: Double,
    val offlineEnabled: Boolean,
    /** Temperature must move this far back inside the range before the alert is cleared. */
    val hysteresis: Double = 1.0,
    /** Repeat an active alert every N minutes; 0 = alert once. */
    val repeatMinutes: Int = 10,
    /** Alert when temperature rises by [riseDelta] °C or more within [riseWindowMinutes]. */
    val riseEnabled: Boolean = false,
    val riseDelta: Double = 5.0,
    val riseWindowMinutes: Int = 10,
)

sealed class AlertEvent {
    abstract val kind: AlertKind

    /** Condition started (repeat = false) or is still active and the reminder is due (repeat = true). */
    data class Raised(override val kind: AlertKind, val temperature: Double?, val repeat: Boolean) : AlertEvent()

    /** Condition is over. */
    data class Cleared(override val kind: AlertKind, val temperature: Double?) : AlertEvent()
}

/**
 * Pure state machine: feed it readings, it tells you which notifications to show.
 * [temperature] may be null when the device is offline or the value is missing.
 */
class AlertLogic {
    private val activeSince = mutableMapOf<AlertKind, Long>()
    private val lastNotified = mutableMapOf<AlertKind, Long>()
    private val samples = ArrayDeque<Pair<Long, Double>>()

    /** Temperature change over the rise window (current minus lowest), or null if not enough data. */
    var lastRise: Double? = null
        private set

    fun activeKinds(): Set<AlertKind> = activeSince.keys.toSet()

    fun isActive(kind: AlertKind) = kind in activeSince

    fun reset() {
        activeSince.clear()
        lastNotified.clear()
        samples.clear()
        lastRise = null
    }

    fun update(cfg: AlertConfig, temperature: Double?, online: Boolean, now: Long): List<AlertEvent> {
        val events = mutableListOf<AlertEvent>()

        val offline = cfg.offlineEnabled && !online
        step(AlertKind.OFFLINE, offline, !offline, cfg, temperature, now, events)

        // While offline the temperature is stale; keep the temperature alerts as they are.
        if (online && temperature != null) {
            step(
                AlertKind.HIGH,
                raise = cfg.highEnabled && temperature >= cfg.high,
                clear = !cfg.highEnabled || temperature < cfg.high - cfg.hysteresis,
                cfg, temperature, now, events,
            )
            step(
                AlertKind.LOW,
                raise = cfg.lowEnabled && temperature <= cfg.low,
                clear = !cfg.lowEnabled || temperature > cfg.low + cfg.hysteresis,
                cfg, temperature, now, events,
            )

            val window = cfg.riseWindowMinutes.coerceAtLeast(1) * 60_000L
            samples.addLast(now to temperature)
            while (samples.isNotEmpty() && now - samples.first().first > window) samples.removeFirst()
            val rise = if (samples.size >= 2) temperature - samples.minOf { it.second } else null
            lastRise = rise
            step(
                AlertKind.RISING,
                raise = cfg.riseEnabled && rise != null && rise >= cfg.riseDelta,
                clear = !cfg.riseEnabled || rise == null || rise < cfg.riseDelta / 2,
                cfg, temperature, now, events,
            )
        }
        return events
    }

    private fun step(
        kind: AlertKind, raise: Boolean, clear: Boolean, cfg: AlertConfig,
        temperature: Double?, now: Long, out: MutableList<AlertEvent>,
    ) {
        val active = kind in activeSince
        when {
            !active && raise -> {
                activeSince[kind] = now
                lastNotified[kind] = now
                out += AlertEvent.Raised(kind, temperature, repeat = false)
            }
            active && clear && !raise -> {
                activeSince.remove(kind)
                lastNotified.remove(kind)
                out += AlertEvent.Cleared(kind, temperature)
            }
            active && raise && cfg.repeatMinutes > 0 -> {
                val last = lastNotified[kind] ?: now
                if (now - last >= cfg.repeatMinutes * 60_000L) {
                    lastNotified[kind] = now
                    out += AlertEvent.Raised(kind, temperature, repeat = true)
                }
            }
        }
    }
}
