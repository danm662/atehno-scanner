package com.kotel.monitor

import android.app.Activity
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import java.util.Locale

/** Dialogs and formatting shared by the dashboard and the fuel screen. */
object FuelUi {
    fun lei(v: Double) = String.format(Locale.US, if (v >= 100) "%.0f лей" else "%.1f лей", v)
    fun num(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.1f", v)

    fun units(v: Double, unitName: String): String {
        if (unitName != "мешок") return "${num(v)} $unitName"
        val n = v.toLong()
        val word = if (v != Math.floor(v)) "мешка" else Report.plural(n.toInt(), "мешок", "мешка", "мешков")
        return "${num(v)} $word"
    }

    fun days(d: Double): String = when {
        d < 1 -> "меньше суток"
        d < 2 -> "≈ 1 день"
        else -> "≈ ${d.toInt()} ${Report.plural(d.toInt(), "день", "дня", "дней")}"
    }

    /** One-line stock summary for the dashboard. */
    fun summary(s: Settings, now: Long = System.currentTimeMillis()): String {
        val book = s.fuel()
        if (book.purchases.isEmpty()) return "Добавьте покупку топлива — приложение посчитает расход и цену часа тепла"
        val stock = book.inStock()
        val sb = StringBuilder()
        if (stock.isEmpty()) sb.append("⚠️ Топливо закончилось") else {
            sb.append("На складе: ")
            sb.append(stock.joinToString(", ") { "${it.type.emoji} ${units(book.remaining(it), it.unitName)}" })
            book.daysLeft(now)?.let { sb.append("\nХватит ").append(days(it)) }
        }
        book.statsByType().firstOrNull()?.leiPerDay?.let { sb.append("\nОтопление стоит ≈ ${lei(it)} в сутки") }
        return sb.toString()
    }

    /** "Сгорел мешок": pick the purchase (if several) and the amount, then record it. */
    fun burn(activity: Activity, s: Settings, onDone: () -> Unit) {
        val book = s.fuel()
        val stock = book.inStock().sortedBy { it.id }
        if (stock.isEmpty()) {
            MaterialAlertDialogBuilder(activity)
                .setTitle("Топливо не добавлено")
                .setMessage("Сначала отметьте покупку: что купили, сколько мешков, вес и цену.")
                .setPositiveButton("Добавить покупку") { _, _ -> purchase(activity, s, onDone) }
                .setNegativeButton("Отмена", null)
                .show()
            return
        }
        if (stock.size == 1) {
            amount(activity, s, stock[0], onDone)
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Что сгорело?")
            .setItems(stock.map { "${it.type.emoji} ${it.title} — осталось ${units(book.remaining(it), it.unitName)}" }
                .toTypedArray()) { _, i -> amount(activity, s, stock[i], onDone) }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun amount(activity: Activity, s: Settings, p: Purchase, onDone: () -> Unit) {
        val options = listOf(1.0, 0.5, 2.0)
        MaterialAlertDialogBuilder(activity)
            .setTitle("${p.type.emoji} ${p.title}: сколько сгорело?")
            .setItems(options.map { units(it, p.unitName) }.toTypedArray()) { _, i -> record(activity, s, p, options[i], onDone) }
            .setNegativeButton("Отмена", null)
            .show()
    }

    /** Records a burn without any UI (also used by the widget). Returns the burn and the updated book. */
    fun recordBurn(ctx: Context, s: Settings, p: Purchase, units: Double): Pair<Burn, FuelBook> {
        val book = s.fuel()
        val history = History(ctx)
        val outdoor = History.outdoor(ctx)
        val now = System.currentTimeMillis()
        val burn = book.addBurn(now, p.id, units, avgOutdoorSince = { outdoor.average(it) }) { history.average(it) }
        s.saveFuel(book)
        checkMaintenance(ctx, s, now)
        val left = book.totalInStock()
        if (left <= s.lowStockUnits) Notifications.lowStock(ctx, left, p.unitName, book.daysLeft(now))
        KotelWidget.updateAll(ctx)
        return burn to book
    }

    private fun record(activity: Activity, s: Settings, p: Purchase, units: Double, onDone: () -> Unit) {
        val (burn, book) = recordBurn(activity, s, p, units)
        val msg = buildString {
            append("Записал. ")
            burn.minutes?.let { append("${units(units, p.unitName).replaceFirstChar { c -> c.uppercase() }} горел ${duration(it)}. ") }
            append("Осталось ${units(book.remaining(p), p.unitName)}")
        }
        val root = activity.findViewById<View>(android.R.id.content)
        Snackbar.make(root, msg, Snackbar.LENGTH_LONG).setAction("Отменить") {
            val b = s.fuel(); b.undoLastBurn(); s.saveFuel(b); onDone()
        }.show()
        onDone()
    }

    fun duration(minutes: Long) = if (minutes < 60) "$minutes мин" else "${minutes / 60} ч ${minutes % 60} мин"

    /** "Купил топливо" form. */
    fun purchase(activity: Activity, s: Settings, onDone: () -> Unit) {
        val v = LayoutInflater.from(activity).inflate(R.layout.dialog_purchase, null)
        val spType = v.findViewById<Spinner>(R.id.spType)
        val etName = v.findViewById<EditText>(R.id.etName)
        val etSupplier = v.findViewById<android.widget.AutoCompleteTextView>(R.id.etSupplier)
        val etUnits = v.findViewById<EditText>(R.id.etUnits)
        val etUnitName = v.findViewById<EditText>(R.id.etUnitName)
        val etKg = v.findViewById<EditText>(R.id.etKg)
        val etPrice = v.findViewById<EditText>(R.id.etPrice)
        val tvTotal = v.findViewById<TextView>(R.id.tvTotal)
        val types = FuelType.entries
        spType.adapter = ArrayAdapter(
            activity, android.R.layout.simple_spinner_dropdown_item, types.map { "${it.emoji} ${it.title}" }
        )
        val book = s.fuel()
        etSupplier.setAdapter(
            ArrayAdapter(activity, android.R.layout.simple_list_item_1,
                book.purchases.map { it.supplier.trim() }.filter { it.isNotEmpty() }.distinct())
        )

        fun d(e: EditText) = e.text.toString().trim().replace(',', '.').toDoubleOrNull()
        fun updateTotal() {
            val u = d(etUnits); val price = d(etPrice); val kg = d(etKg)
            tvTotal.text = if (u != null && price != null) buildString {
                append("Итого: ${lei(u * price)}")
                if (kg != null && kg > 0) append(String.format(Locale.US, " · %.0f кг · %.2f лей/кг", u * kg, price / kg))
            } else ""
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) = updateTotal()
        }
        listOf(etUnits, etKg, etPrice).forEach { it.addTextChangedListener(watcher) }
        // Prefill from the last purchase of the chosen type.
        spType.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, pos: Int, id: Long) {
                val last = book.purchases.filter { it.type == types[pos] }.maxByOrNull { it.id } ?: return
                etName.setText(last.name)
                etSupplier.setText(last.supplier, false)
                etUnitName.setText(last.unitName)
                etKg.setText(num(last.kgPerUnit))
                etPrice.setText(num(last.pricePerUnit))
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        book.purchases.maxByOrNull { it.id }?.let { spType.setSelection(types.indexOf(it.type)) }

        MaterialAlertDialogBuilder(activity)
            .setTitle("Купил топливо")
            .setView(v)
            .setPositiveButton("Сохранить") { _, _ ->
                val u = d(etUnits)
                val price = d(etPrice)
                if (u == null || u <= 0 || price == null || price < 0) {
                    Toast.makeText(activity, "Укажите количество и цену", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val b = s.fuel()
                b.purchases += Purchase(
                    System.currentTimeMillis(), types[spType.selectedItemPosition], etName.text.toString().trim(),
                    u, etUnitName.text.toString().trim().ifEmpty { "мешок" }, d(etKg) ?: 0.0, price,
                    etSupplier.text.toString().trim(),
                )
                s.saveFuel(b)
                Toast.makeText(activity, "Покупка сохранена", Toast.LENGTH_SHORT).show()
                onDone()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
