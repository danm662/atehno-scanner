package com.kotel.monitor

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Fuel economy: stock, purchases, burns and which fuel is cheapest per hour of heat. */
class FuelActivity : AppCompatActivity() {
    private lateinit var s: Settings

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_fuel)
        s = Settings(this)
        applyInsets(this, R.id.scroll, R.id.root)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnBurn).setOnClickListener { FuelUi.burn(this, s) { render() } }
        findViewById<View>(R.id.btnBuy).setOnClickListener { FuelUi.purchase(this, s) { render() } }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val book = s.fuel()
        val now = System.currentTimeMillis()
        val month = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        }.timeInMillis

        findViewById<TextView>(R.id.tvStock).text = buildString {
            append(FuelUi.summary(s, now))
            if (book.purchases.isNotEmpty()) {
                append("\n\nСожгли за 7 дней: ${FuelUi.lei(book.burnedMoneySince(now - 7 * FuelBook.DAY_MS))}")
                append("\nКуплено в этом месяце: ${FuelUi.lei(book.spentSince(month))}")
                append("\nВсего потрачено: ${FuelUi.lei(book.purchases.sumOf { it.totalPrice })}")
            }
        }

        val stats = book.statsByType()
        val best = book.best()
        val cardBest = findViewById<View>(R.id.cardBest)
        cardBest.visibility = if (best != null || stats.isNotEmpty()) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.tvBest).text = when {
            best != null && stats.size >= 2 -> {
                val worst = stats.last()
                val save = (worst.leiPerHour!! - best.leiPerHour!!) * 24 * 30
                "🏆 Выгоднее всего: ${best.type.emoji} ${best.type.title} — ${FuelUi.lei(best.leiPerHour!!)} за час тепла\n" +
                    "По сравнению с «${worst.type.title}» экономия ≈ ${FuelUi.lei(save)} в месяц"
            }
            best != null -> "📊 ${best.type.emoji} ${best.type.title}: ${FuelUi.lei(best.leiPerHour!!)} за час тепла.\n" +
                "Попробуйте другое топливо и отмечайте мешки — приложение сравнит."
            else -> "📊 Нужно ещё немного отметок (≥ 3 часов горения), чтобы сравнить топливо."
        }

        val listStats = findViewById<LinearLayout>(R.id.listStats)
        listStats.removeAllViews()
        if (stats.isEmpty()) listStats.addView(card("Отметьте «Сгорел мешок» хотя бы 2 раза подряд — появится расход и цена часа тепла.", false))
        for (st in stats) {
            listStats.addView(card(buildString {
                append("${st.type.emoji} ${st.type.title}${if (st == best) "  🏆" else ""}\n")
                st.leiPerHour?.let { append("Час тепла: ${FuelUi.lei(it)}  ·  сутки: ${FuelUi.lei(it * 24)}\n") }
                st.hoursPerUnit?.let { append(String.format(Locale.US, "Один мешок горит: %.1f ч\n", it)) }
                st.kgPerHour?.let { append(String.format(Locale.US, "Расход: %.1f кг/ч", it)) }
                st.leiPerKg?.let { append(String.format(Locale.US, "  ·  %.2f лей/кг", it)) }
                st.avgTemp?.let { append(String.format(Locale.US, "\nСредняя температура котла: %.0f°", it)) }
                append(String.format(Locale.US, "\nДанных: %.0f ч, %s", st.hours, FuelUi.num(st.unitsBurned) + " шт."))
            }, st == best))
        }

        val dateFmt = SimpleDateFormat("d MMM", Locale("ru"))
        val listPurchases = findViewById<LinearLayout>(R.id.listPurchases)
        listPurchases.removeAllViews()
        if (book.purchases.isEmpty()) listPurchases.addView(card("Нажмите «➕ Купил», например: Брикеты, 5 мешков, 25 кг, 163 лей.", false))
        for (p in book.purchases.sortedByDescending { it.id }) {
            val v = card(buildString {
                append("${p.type.emoji} ${p.title} · ${dateFmt.format(Date(p.id))}\n")
                append("${FuelUi.units(p.units, p.unitName)} × ${FuelUi.lei(p.pricePerUnit)} = ${FuelUi.lei(p.totalPrice)}")
                p.pricePerKg?.let { append(String.format(Locale.US, "  (%.2f лей/кг)", it)) }
                append("\nОсталось: ${FuelUi.units(book.remaining(p).coerceAtLeast(0.0), p.unitName)}")
            }, false)
            v.setOnLongClickListener {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Удалить покупку?")
                    .setMessage("${p.title}: ${FuelUi.units(p.units, p.unitName)}. Отметки сгорания этой покупки тоже удалятся.")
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
            listPurchases.addView(v)
        }

        val listBurns = findViewById<LinearLayout>(R.id.listBurns)
        listBurns.removeAllViews()
        val timeFmt = SimpleDateFormat("d MMM, HH:mm", Locale("ru"))
        val recent = book.burns.sortedByDescending { it.time }.take(10)
        if (recent.isEmpty()) listBurns.addView(card("Пока нет отметок", false))
        for (b in recent) {
            val p = book.purchase(b.purchaseId)
            listBurns.addView(card(buildString {
                append("${p?.type?.emoji ?: "🔥"} ${timeFmt.format(Date(b.time))} · ${FuelUi.units(b.units, p?.unitName ?: "мешок")}")
                b.minutes?.let { append(" · горел ${FuelUi.duration(it)}") }
                b.avgTemp?.let { append(String.format(Locale.US, " · ≈%.0f°", it)) }
            }, false))
        }
    }

    private fun card(text: String, highlight: Boolean): View {
        val d = resources.displayMetrics.density
        val card = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
            radius = 20 * d
            setCardBackgroundColor(0xFF181C23.toInt())
            strokeColor = if (highlight) GaugeView.COLOR_OK else 0xFF232833.toInt()
            strokeWidth = (1 * d).toInt()
            cardElevation = 0f
            isClickable = true
        }
        card.addView(TextView(this).apply {
            this.text = text
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            setLineSpacing(4 * d, 1f)
            val p = (14 * d).toInt()
            setPadding(p, p, p, p)
        })
        return card
    }
}
