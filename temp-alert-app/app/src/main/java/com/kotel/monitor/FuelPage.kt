package com.kotel.monitor

import android.app.Activity
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** "Топливо" tab: stock, season budget, fuel comparison, suppliers, purchases, burns. */
class FuelPage(private val activity: Activity, private val s: Settings) {
    init {
        activity.findViewById<View>(R.id.fuelBtnBurn).setOnClickListener { FuelUi.burn(activity, s) { render() } }
        activity.findViewById<View>(R.id.fuelBtnBuy).setOnClickListener { FuelUi.purchase(activity, s) { render() } }
        activity.findViewById<View>(R.id.fuelBtnBudget).setOnClickListener { editBudget() }
    }

    private fun <T : View> v(id: Int): T = activity.findViewById(id)

    fun render() {
        val book = s.fuel()
        val now = System.currentTimeMillis()
        val month = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        }.timeInMillis

        // Stock hero
        val stock = book.inStock()
        v<TextView>(R.id.fuelStock).text = when {
            book.purchases.isEmpty() -> "Пока пусто — нажмите «➕ Купил»"
            stock.isEmpty() -> "⚠️ Топливо закончилось"
            else -> stock.joinToString("\n") { "${it.type.emoji} ${it.title}: ${FuelUi.units(book.remaining(it), it.unitName)}" } +
                (book.daysLeft(now)?.let { "\nХватит ${FuelUi.days(it)}" } ?: "")
        }
        v<TextView>(R.id.fuelMoney).text = if (book.purchases.isEmpty()) "" else buildString {
            book.statsByType().firstOrNull()?.leiPerDay?.let { append("Отопление ≈ ${FuelUi.lei(it)} в сутки\n") }
            append("Сожгли за 7 дней: ${FuelUi.lei(book.burnedMoneySince(now - 7 * FuelBook.DAY_MS))}\n")
            append("Куплено в этом месяце: ${FuelUi.lei(book.spentSince(month))}")
        }

        renderBudget(book, now)
        renderBest(book)

        val listStats = v<LinearLayout>(R.id.fuelStats)
        listStats.removeAllViews()
        val stats = book.statsByType()
        val best = book.best()
        if (stats.isEmpty()) listStats.addView(infoCard(activity, "Отмечайте «Сгорел мешок» каждый раз, когда мешок прогорел — появится расход и цена часа тепла."))
        for (st in stats) {
            listStats.addView(infoCard(activity, buildString {
                append("${st.type.emoji} ${st.type.title}${if (st == best) "  🏆" else ""}\n")
                st.leiPerHour?.let { append("Час тепла: ${FuelUi.lei(it)} · сутки: ${FuelUi.lei(it * 24)}\n") }
                if (st.avgOutdoor != null) st.leiPerNormHour?.let {
                    append(String.format(Locale.US, "При 0° на улице: %s/час (было в среднем %.0f°)\n", FuelUi.lei(it), st.avgOutdoor))
                }
                st.hoursPerUnit?.let { append(String.format(Locale.US, "Один мешок горит %.1f ч\n", it)) }
                st.kgPerHour?.let { append(String.format(Locale.US, "Расход %.1f кг/ч", it)) }
                st.leiPerKg?.let { append(String.format(Locale.US, " · %.2f лей/кг", it)) }
                st.avgTemp?.let { append(String.format(Locale.US, "\nКотёл в среднем %.0f°", it)) }
                append(String.format(Locale.US, "\nДанных: %.0f ч", st.hours))
            }, if (st == best) GaugeView.COLOR_OK else null))
        }

        // Suppliers
        val listSup = v<LinearLayout>(R.id.fuelSuppliers)
        listSup.removeAllViews()
        val sup = book.suppliers()
        if (sup.isEmpty()) listSup.addView(infoCard(activity, "Указывайте «Где купили» в покупке — приложение подскажет, у кого дешевле."))
        for (type in sup.map { it.type }.distinct()) {
            val rows = sup.filter { it.type == type }
            val cheapest = book.cheapestSupplier(type)
            listSup.addView(infoCard(activity, buildString {
                append("${type.emoji} ${type.title}\n")
                rows.forEach { r ->
                    append(if (r == cheapest) "🏆 " else "• ")
                    append(r.supplier).append(": ")
                    append(r.leiPerKg?.let { String.format(Locale.US, "%.2f лей/кг", it) } ?: FuelUi.lei(r.pricePerUnit) + " за шт.")
                    append(" (${r.purchases} ${Report.plural(r.purchases, "покупка", "покупки", "покупок")})\n")
                }
                if (cheapest != null) {
                    val worst = rows.filter { it.leiPerKg != null }.maxByOrNull { it.leiPerKg!! }!!
                    val diff = (worst.leiPerKg!! - cheapest.leiPerKg!!) / worst.leiPerKg * 100
                    append(String.format(Locale.US, "У «%s» дешевле на %.0f%%", cheapest.supplier, diff))
                }
            }.trimEnd()))
        }

        // Purchases
        val dateFmt = SimpleDateFormat("d MMM", Locale("ru"))
        val listP = v<LinearLayout>(R.id.fuelPurchases)
        listP.removeAllViews()
        if (book.purchases.isEmpty()) listP.addView(infoCard(activity, "Например: Брикеты, 5 мешков по 25 кг, 163 лей за мешок."))
        for (p in book.purchases.sortedByDescending { it.id }) {
            val card = infoCard(activity, buildString {
                append("${p.type.emoji} ${p.title} · ${dateFmt.format(Date(p.id))}")
                if (p.supplier.isNotBlank()) append(" · ${p.supplier}")
                append("\n${FuelUi.units(p.units, p.unitName)} × ${FuelUi.lei(p.pricePerUnit)} = ${FuelUi.lei(p.totalPrice)}")
                p.pricePerKg?.let { append(String.format(Locale.US, " (%.2f лей/кг)", it)) }
                append("\nОсталось: ${FuelUi.units(book.remaining(p).coerceAtLeast(0.0), p.unitName)}")
            })
            card.setOnLongClickListener {
                MaterialAlertDialogBuilder(activity)
                    .setTitle("Удалить покупку?")
                    .setMessage("${p.title}: ${FuelUi.units(p.units, p.unitName)}. Отметки этой покупки тоже удалятся.")
                    .setPositiveButton("Удалить") { _, _ ->
                        val b = s.fuel()
                        b.purchases.removeAll { it.id == p.id }
                        b.burns.removeAll { it.purchaseId == p.id }
                        s.saveFuel(b)
                        render()
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
                true
            }
            listP.addView(card)
        }

        // Burns
        val listB = v<LinearLayout>(R.id.fuelBurns)
        listB.removeAllViews()
        val timeFmt = SimpleDateFormat("d MMM, HH:mm", Locale("ru"))
        val recent = book.burns.sortedByDescending { it.time }.take(10)
        if (recent.isEmpty()) listB.addView(infoCard(activity, "Пока нет отметок"))
        for (b in recent) {
            val p = book.purchase(b.purchaseId)
            listB.addView(infoCard(activity, buildString {
                append("${p?.type?.emoji ?: "🔥"} ${timeFmt.format(Date(b.time))} · ${FuelUi.units(b.units, p?.unitName ?: "мешок")}")
                b.minutes?.let { append("\nгорел ${FuelUi.duration(it)}") }
                b.avgTemp?.let { append(String.format(Locale.US, " · котёл ≈%.0f°", it)) }
                b.outdoor?.let { append(String.format(Locale.US, " · улица %.0f°", it)) }
            }))
        }
    }

    private fun renderBudget(book: FuelBook, now: Long) {
        val bar = v<LinearProgressIndicator>(R.id.fuelBudgetBar)
        val text = v<TextView>(R.id.fuelBudget)
        val (start, end) = FuelBook.seasonBounds(now)
        if (s.budget <= 0) {
            bar.visibility = View.GONE
            text.text = "Задайте сумму на зиму — приложение покажет, сколько потрачено и хватит ли до весны." +
                "\nПотрачено с 1 сентября: ${FuelUi.lei(book.spentSince(start))}"
            return
        }
        val st = book.budget(now, s.budget, start, end)
        bar.visibility = View.VISIBLE
        bar.progress = (st.progress.coerceAtMost(1.0) * 1000).toInt()
        bar.setIndicatorColor(
            when {
                st.enough == false || st.left < 0 -> GaugeView.COLOR_HOT
                st.progress > 0.8 -> GaugeView.COLOR_WARN
                else -> GaugeView.COLOR_OK
            }
        )
        text.text = buildString {
            append("Потрачено ${FuelUi.lei(st.spent)} из ${FuelUi.lei(st.budget)}")
            append(if (st.left >= 0) " · осталось ${FuelUi.lei(st.left)}" else " · перерасход ${FuelUi.lei(-st.left)}")
            append("\nДо 1 мая: ${st.daysToEnd} ${Report.plural(st.daysToEnd, "день", "дня", "дней")}")
            if (st.stockValue > 0) append(" · топлива на складе на ${FuelUi.lei(st.stockValue)}")
            val p = st.projectedTotal
            if (p == null) append("\nПрогноз появится после нескольких отметок «Сгорел мешок»")
            else if (st.enough == true) append("\n✅ При нынешнем расходе хватит: всего за сезон ≈ ${FuelUi.lei(p)}")
            else append("\n⚠️ Не хватит ≈ ${FuelUi.lei(p - st.budget)}: прогноз за сезон ${FuelUi.lei(p)}")
        }
    }

    private fun renderBest(book: FuelBook) {
        val stats = book.statsByType()
        val best = book.best()
        val card = v<View>(R.id.fuelCardBest)
        val t = v<TextView>(R.id.fuelBest)
        card.visibility = if (book.purchases.isEmpty()) View.GONE else View.VISIBLE
        t.text = when {
            best != null && stats.size >= 2 -> {
                val worst = stats.last()
                val save = (worst.compareLeiPerHour!! - best.compareLeiPerHour!!) * 24 * 30
                "🏆 Выгоднее всего: ${best.type.emoji} ${best.type.title}\n" +
                    "${FuelUi.lei(best.compareLeiPerHour!!)} за час тепла" +
                    (if (best.avgOutdoor != null) " (с поправкой на погоду)" else "") +
                    "\nЭкономия ≈ ${FuelUi.lei(save)} в месяц по сравнению с «${worst.type.title}»"
            }
            best != null -> "📊 ${best.type.emoji} ${best.type.title}: ${FuelUi.lei(best.compareLeiPerHour!!)} за час тепла.\n" +
                "Попробуйте другое топливо — приложение сравнит."
            else -> "📊 Сравнение появится после ~3 часов отмеченного горения."
        }
    }

    private fun editBudget() {
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            hint = "Например, 15000"
            if (s.budget > 0) setText(FuelUi.num(s.budget))
            val p = (20 * activity.resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Бюджет на сезон, лей")
            .setMessage("Сезон: 1 сентября – 1 мая. 0 — выключить.")
            .setView(input)
            .setPositiveButton("Сохранить") { _, _ ->
                s.budget = input.text.toString().replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                render()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
