package com.kotel.monitor

import org.json.JSONArray
import org.json.JSONObject

enum class FuelType(val title: String, val emoji: String) {
    BRIQUETTE("Брикеты", "🧱"),
    WOOD("Дрова", "🪵"),
    COAL("Уголь", "⚫"),
    PELLET("Пеллеты", "🟤"),
    OTHER("Другое", "🔥"),
}

/** A fuel purchase, e.g. 5 bags × 25 kg × 163 lei. */
data class Purchase(
    val id: Long,
    val type: FuelType,
    val name: String,
    val units: Double,
    val unitName: String,
    val kgPerUnit: Double,
    val pricePerUnit: Double,
) {
    val totalPrice get() = units * pricePerUnit
    val pricePerKg get() = if (kgPerUnit > 0) pricePerUnit / kgPerUnit else null
    val title get() = name.ifBlank { type.title }
}

/**
 * "Сгорел мешок": [units] of purchase [purchaseId] burned out at [time].
 * [minutes] is how long they lasted (time since the previous mark), [avgTemp] the boiler average meanwhile.
 */
data class Burn(val time: Long, val purchaseId: Long, val units: Double, val minutes: Long?, val avgTemp: Double?)

data class FuelStats(
    val type: FuelType,
    val unitsBurned: Double,
    val kgBurned: Double,
    val spent: Double,
    val hours: Double,
    val avgTemp: Double?,
) {
    /** Cost of one hour of heating — the main "which fuel is cheaper" number. */
    val leiPerHour get() = if (hours > 0) spent / hours else null
    val kgPerHour get() = if (hours > 0 && kgBurned > 0) kgBurned / hours else null
    val hoursPerUnit get() = if (unitsBurned > 0 && hours > 0) hours / unitsBurned else null
    val leiPerKg get() = if (kgBurned > 0) spent / kgBurned else null
    val leiPerDay get() = leiPerHour?.times(24)
}

/** Fuel purchases, stock and burn statistics. Pure logic; persisted as JSON. */
class FuelBook(
    val purchases: MutableList<Purchase> = mutableListOf(),
    val burns: MutableList<Burn> = mutableListOf(),
) {
    fun purchase(id: Long) = purchases.firstOrNull { it.id == id }

    fun remaining(p: Purchase): Double = p.units - burns.filter { it.purchaseId == p.id }.sumOf { it.units }

    fun inStock(): List<Purchase> = purchases.filter { remaining(it) > 1e-6 }

    /** Purchase to burn by default: the oldest one still in stock. */
    fun current(): Purchase? = inStock().minByOrNull { it.id }

    /** Records a burned unit; the duration is measured from the previous mark (if within [MAX_GAP_MS]). */
    fun addBurn(time: Long, purchaseId: Long, units: Double, avgTempSince: (Long) -> Double?): Burn {
        val prev = burns.maxOfOrNull { it.time }
        val minutes = prev?.let { time - it }?.takeIf { it in 1..MAX_GAP_MS }?.div(60_000)
        val burn = Burn(time, purchaseId, units, minutes, prev?.let { avgTempSince(it) })
        burns += burn
        return burn
    }

    fun undoLastBurn(): Burn? = burns.maxByOrNull { it.time }?.also { burns.remove(it) }

    fun statsByType(): List<FuelStats> = burns.groupBy { purchase(it.purchaseId)?.type ?: FuelType.OTHER }
        .map { (type, list) ->
            var units = 0.0
            var kg = 0.0
            var spent = 0.0
            var minutes = 0.0
            var tempWeighted = 0.0
            var tempMinutes = 0.0
            for (b in list) {
                val p = purchase(b.purchaseId) ?: continue
                // Only burns with a known duration count, so lei/hour compares like with like.
                val m = b.minutes ?: continue
                units += b.units
                kg += b.units * p.kgPerUnit
                spent += b.units * p.pricePerUnit
                minutes += m
                b.avgTemp?.let { tempWeighted += it * m; tempMinutes += m }
            }
            FuelStats(type, units, kg, spent, minutes / 60.0, if (tempMinutes > 0) tempWeighted / tempMinutes else null)
        }
        .filter { it.hours > 0 }
        .sortedBy { it.leiPerHour ?: Double.MAX_VALUE }

    /** Cheapest fuel per hour of heating, once there are at least [MIN_HOURS] of data. */
    fun best(): FuelStats? = statsByType().filter { it.hours >= MIN_HOURS }.minByOrNull { it.leiPerHour!! }

    /** Average units burned per day over the last [days] days. */
    fun unitsPerDay(now: Long, days: Int = 7): Double? {
        val since = now - days * DAY_MS
        val recent = burns.filter { it.time >= since }
        if (recent.size < 2) return null
        val span = (now - recent.minOf { it.time }).coerceAtLeast(DAY_MS / 2)
        return recent.sumOf { it.units } / (span.toDouble() / DAY_MS)
    }

    fun totalInStock(): Double = inStock().sumOf { remaining(it) }

    /** How many days the stock lasts at the recent pace. */
    fun daysLeft(now: Long): Double? {
        val perDay = unitsPerDay(now) ?: return null
        return if (perDay > 0) totalInStock() / perDay else null
    }

    fun spentSince(time: Long): Double = purchases.filter { it.id >= time }.sumOf { it.totalPrice }

    /** Money burned (by consumption, not purchase) since [time]. */
    fun burnedMoneySince(time: Long): Double = burns.filter { it.time >= time }
        .sumOf { b -> b.units * (purchase(b.purchaseId)?.pricePerUnit ?: 0.0) }

    fun toJson(): String = JSONObject()
        .put("purchases", JSONArray().apply {
            purchases.forEach {
                put(
                    JSONObject().put("id", it.id).put("type", it.type.name).put("name", it.name)
                        .put("units", it.units).put("unitName", it.unitName)
                        .put("kgPerUnit", it.kgPerUnit).put("pricePerUnit", it.pricePerUnit)
                )
            }
        })
        .put("burns", JSONArray().apply {
            burns.forEach {
                put(
                    JSONObject().put("time", it.time).put("purchaseId", it.purchaseId).put("units", it.units)
                        .put("minutes", it.minutes ?: JSONObject.NULL).put("avgTemp", it.avgTemp ?: JSONObject.NULL)
                )
            }
        })
        .toString()

    companion object {
        const val DAY_MS = 24 * 3600_000L
        /** A gap longer than this means the boiler was not running continuously. */
        const val MAX_GAP_MS = 24 * 3600_000L
        const val MIN_HOURS = 3.0

        fun fromJson(json: String?): FuelBook {
            if (json.isNullOrBlank()) return FuelBook()
            return try {
                val o = JSONObject(json)
                val ps = o.optJSONArray("purchases") ?: JSONArray()
                val bs = o.optJSONArray("burns") ?: JSONArray()
                FuelBook(
                    (0 until ps.length()).map { i ->
                        val p = ps.getJSONObject(i)
                        Purchase(
                            p.getLong("id"),
                            runCatching { FuelType.valueOf(p.getString("type")) }.getOrDefault(FuelType.OTHER),
                            p.optString("name"), p.getDouble("units"), p.optString("unitName", "мешок"),
                            p.optDouble("kgPerUnit", 0.0), p.getDouble("pricePerUnit"),
                        )
                    }.toMutableList(),
                    (0 until bs.length()).map { i ->
                        val b = bs.getJSONObject(i)
                        Burn(
                            b.getLong("time"), b.getLong("purchaseId"), b.getDouble("units"),
                            if (b.isNull("minutes")) null else b.getLong("minutes"),
                            if (b.isNull("avgTemp")) null else b.getDouble("avgTemp"),
                        )
                    }.toMutableList(),
                )
            } catch (_: Exception) {
                FuelBook()
            }
        }
    }
}
