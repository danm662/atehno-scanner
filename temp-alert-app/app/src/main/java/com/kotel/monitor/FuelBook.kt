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
    val supplier: String = "",
) {
    val totalPrice get() = units * pricePerUnit
    val pricePerKg get() = if (kgPerUnit > 0) pricePerUnit / kgPerUnit else null
    val title get() = name.ifBlank { type.title }
}

/**
 * "Сгорел мешок": [units] of purchase [purchaseId] burned out at [time].
 * [minutes] is how long they lasted (time since the previous mark), [avgTemp] the boiler average meanwhile.
 */
data class Burn(
    val time: Long, val purchaseId: Long, val units: Double, val minutes: Long?, val avgTemp: Double?,
    /** Average outdoor temperature while it burned, if known. */
    val outdoor: Double? = null,
)

data class FuelStats(
    val type: FuelType,
    val unitsBurned: Double,
    val kgBurned: Double,
    val spent: Double,
    val hours: Double,
    val avgTemp: Double?,
    /** Hours converted to an outdoor temperature of 0 °C (colder weather burns fuel faster). */
    val normHours: Double = hours,
    val avgOutdoor: Double? = null,
) {
    /** Cost of one hour of heating — the main "which fuel is cheaper" number. */
    val leiPerHour get() = if (hours > 0) spent / hours else null
    /** Cost of one hour of heating as if it were 0 °C outside — fair comparison across weather. */
    val leiPerNormHour get() = if (normHours > 0) spent / normHours else null
    /** Number used to pick the best fuel: weather-adjusted when outdoor data exists. */
    val compareLeiPerHour get() = if (avgOutdoor != null) leiPerNormHour else leiPerHour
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
    fun addBurn(
        time: Long, purchaseId: Long, units: Double,
        avgOutdoorSince: (Long) -> Double? = { null },
        avgTempSince: (Long) -> Double?,
    ): Burn {
        val prev = burns.maxOfOrNull { it.time }
        val minutes = prev?.let { time - it }?.takeIf { it in 1..MAX_GAP_MS }?.div(60_000)
        val burn = Burn(time, purchaseId, units, minutes, prev?.let { avgTempSince(it) }, prev?.let { avgOutdoorSince(it) })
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
            var normMinutes = 0.0
            var outWeighted = 0.0
            var outMinutes = 0.0
            for (b in list) {
                val p = purchase(b.purchaseId) ?: continue
                // Only burns with a known duration count, so lei/hour compares like with like.
                val m = b.minutes ?: continue
                units += b.units
                kg += b.units * p.kgPerUnit
                spent += b.units * p.pricePerUnit
                minutes += m
                b.avgTemp?.let { tempWeighted += it * m; tempMinutes += m }
                normMinutes += m * weatherFactor(b.outdoor)
                b.outdoor?.let { outWeighted += it * m; outMinutes += m }
            }
            FuelStats(
                type, units, kg, spent, minutes / 60.0,
                if (tempMinutes > 0) tempWeighted / tempMinutes else null,
                normMinutes / 60.0,
                if (outMinutes > 0) outWeighted / outMinutes else null,
            )
        }
        .filter { it.hours > 0 }
        .sortedBy { it.compareLeiPerHour ?: Double.MAX_VALUE }

    /** Cheapest fuel per hour of heating, once there are at least [MIN_HOURS] of data. */
    fun best(): FuelStats? = statsByType().filter { it.hours >= MIN_HOURS }.minByOrNull { it.compareLeiPerHour!! }

    data class SupplierStats(
        val type: FuelType, val supplier: String, val purchases: Int,
        val leiPerKg: Double?, val pricePerUnit: Double, val lastTime: Long,
    )

    /** Average prices per fuel type and supplier, cheapest per kg first. */
    fun suppliers(): List<SupplierStats> = purchases.filter { it.supplier.isNotBlank() }
        .groupBy { it.type to it.supplier.trim() }
        .map { (key, list) ->
            val kg = list.sumOf { it.units * it.kgPerUnit }
            SupplierStats(
                key.first, key.second, list.size,
                if (kg > 0) list.sumOf { it.totalPrice } / kg else null,
                list.sumOf { it.totalPrice } / list.sumOf { it.units },
                list.maxOf { it.id },
            )
        }
        .sortedWith(compareBy({ it.type.ordinal }, { it.leiPerKg ?: it.pricePerUnit }))

    /** Cheapest supplier for [type] by price per kg (needs at least two suppliers). */
    fun cheapestSupplier(type: FuelType): SupplierStats? =
        suppliers().filter { it.type == type && it.leiPerKg != null }.takeIf { it.size >= 2 }?.minByOrNull { it.leiPerKg!! }

    data class BudgetStatus(
        val budget: Double, val spent: Double, val stockValue: Double,
        val leiPerDay: Double?, val daysToEnd: Int, val projectedTotal: Double?,
    ) {
        val left get() = budget - spent
        val enough get() = projectedTotal?.let { it <= budget }
        val progress get() = if (budget > 0) (spent / budget).coerceIn(0.0, 1.5) else 0.0
    }

    /** Season budget: spent since [seasonStart], forecast of the total by [seasonEnd]. */
    fun budget(now: Long, budget: Double, seasonStart: Long, seasonEnd: Long): BudgetStatus {
        val spent = spentSince(seasonStart)
        val stockValue = inStock().sumOf { remaining(it) * it.pricePerUnit }
        val since = now - 7 * DAY_MS
        val recent = burns.filter { it.time >= since }
        val perDay = if (recent.size >= 2) {
            val span = (now - recent.minOf { it.time }).coerceAtLeast(DAY_MS / 2)
            burnedMoneySince(since) / (span.toDouble() / DAY_MS)
        } else null
        val days = ((seasonEnd - now) / DAY_MS).toInt().coerceAtLeast(0)
        val projected = perDay?.let { spent + (it * days - stockValue).coerceAtLeast(0.0) }
        return BudgetStatus(budget, spent, stockValue, perDay, days, projected)
    }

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
                        .put("supplier", it.supplier)
                )
            }
        })
        .put("burns", JSONArray().apply {
            burns.forEach {
                put(
                    JSONObject().put("time", it.time).put("purchaseId", it.purchaseId).put("units", it.units)
                        .put("minutes", it.minutes ?: JSONObject.NULL).put("avgTemp", it.avgTemp ?: JSONObject.NULL)
                        .put("outdoor", it.outdoor ?: JSONObject.NULL)
                )
            }
        })
        .toString()

    companion object {
        const val DAY_MS = 24 * 3600_000L
        /** A gap longer than this means the boiler was not running continuously. */
        const val MAX_GAP_MS = 24 * 3600_000L
        const val MIN_HOURS = 3.0
        /** Indoor temperature the house is heated to, for the weather correction. */
        const val INDOOR = 20.0

        /**
         * How much more heat a house needs than at 0 °C outside (degree-hours model):
         * at −10 °C a bag burns faster, so an hour there counts as 1.5 "0 °C hours".
         */
        fun weatherFactor(outdoor: Double?): Double =
            if (outdoor == null) 1.0 else ((INDOOR - outdoor) / INDOOR).coerceIn(0.25, 3.0)

        /** Heating season boundaries: 1 September – 1 May around [now]. */
        fun seasonBounds(now: Long): Pair<Long, Long> {
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = now }
            val year = cal.get(java.util.Calendar.YEAR)
            val startYear = if (cal.get(java.util.Calendar.MONTH) >= java.util.Calendar.SEPTEMBER) year else year - 1
            fun at(y: Int, m: Int) = java.util.Calendar.getInstance().apply {
                clear(); set(y, m, 1)
            }.timeInMillis
            return at(startYear, java.util.Calendar.SEPTEMBER) to at(startYear + 1, java.util.Calendar.MAY)
        }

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
                            p.optString("supplier", ""),
                        )
                    }.toMutableList(),
                    (0 until bs.length()).map { i ->
                        val b = bs.getJSONObject(i)
                        Burn(
                            b.getLong("time"), b.getLong("purchaseId"), b.getDouble("units"),
                            if (b.isNull("minutes")) null else b.getLong("minutes"),
                            if (b.isNull("avgTemp")) null else b.getDouble("avgTemp"),
                            if (!b.has("outdoor") || b.isNull("outdoor")) null else b.getDouble("outdoor"),
                        )
                    }.toMutableList(),
                )
            } catch (_: Exception) {
                FuelBook()
            }
        }
    }
}
