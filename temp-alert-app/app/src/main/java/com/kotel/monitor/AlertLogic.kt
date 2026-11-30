package com.kotel.monitor

enum class AlertKind { HIGH, LOW, OFFLINE }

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

    fun isActive(kind: AlertKind) = kind in activeSince

    fun reset() {
        activeSince.clear()
        lastNotified.clear()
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
