package ua.deyewidget

import android.app.Activity
import android.graphics.Color
import android.view.inputmethod.InputMethodManager
import android.widget.CheckBox
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class SettingsActivity : Activity() {

    private lateinit var preview: ImageView
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Deye віджет"
        val pr = Updater.prefs(this)
        scroll = ScrollView(this)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(18), px(12), px(18), px(32))
        }
        fun label(t: String) = TextView(this).apply {
            text = t; textSize = 14f; setPadding(0, px(14), 0, 0)
        }
        fun field(v: String, hint: String, password: Boolean = false) = EditText(this).apply {
            setText(v); this.hint = hint; isSingleLine = true
            inputType = if (password)
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }

        preview = ImageView(this).apply {
            adjustViewBounds = true
            setImageBitmap(WidgetRenderer.render(Updater.cached(this@SettingsActivity)))
        }
        root.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        root.addView(TextView(this).apply {
            textSize = 14f
            setPadding(0, px(12), 0, 0)
            text = "Ключі беруться на developer.deyecloud.com → Create App. " +
                "Логін і пароль ті самі, що в додатку Deye Cloud. " +
                "Пароль зберігається лише у вигляді хешу."
        })

        val appId = field(pr.getString("appId", "") ?: "", "AppId")
        val appSecret = field(pr.getString("appSecret", "") ?: "", "AppSecret", true)
        val email = field(pr.getString("email", "") ?: "", "email@example.com")
        val hasPw = !pr.getString("pwHash", "").isNullOrEmpty()
        val password = field("", if (hasPw) "збережено (залиште порожнім)" else "Пароль Deye Cloud", true)
        val base = field(pr.getString("base", DeyeApi.DEFAULT_BASE) ?: DeyeApi.DEFAULT_BASE, DeyeApi.DEFAULT_BASE)
        val station = field(pr.getLong("stationId", 0L).takeIf { it > 0 }?.toString() ?: "", "автоматично")
        station.inputType = InputType.TYPE_CLASS_NUMBER

        root.addView(label("AppId")); root.addView(appId)
        root.addView(label("AppSecret")); root.addView(appSecret)
        root.addView(label("Email акаунта Deye Cloud")); root.addView(email)
        root.addView(label("Пароль Deye Cloud")); root.addView(password)
        root.addView(CheckBox(this).apply {
            text = "Показати пароль"
            setOnCheckedChangeListener { _, on ->
                password.inputType = InputType.TYPE_CLASS_TEXT or
                    if (on) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
                password.setSelection(password.text.length)
            }
        })
        root.addView(label("Сервер API")); root.addView(base)
        root.addView(label("ID станції (необов'язково)")); root.addView(station)

        status = TextView(this).apply { textSize = 15f; setPadding(0, px(14), 0, px(8)) }

        val btn = Button(this).apply { text = "Зберегти й перевірити" }
        btn.setOnClickListener {
            val ed = pr.edit()
                .putString("appId", appId.text.toString().trim())
                .putString("appSecret", appSecret.text.toString().trim())
                .putString("email", email.text.toString().trim())
                .putString("base", base.text.toString().trim().ifEmpty { DeyeApi.DEFAULT_BASE })
                .putLong("stationId", station.text.toString().trim().toLongOrNull() ?: 0L)
                .remove("token").remove("tokenTime").remove("inverterSn")
            val pw = password.text.toString()
            if (pw.isNotEmpty()) ed.putString("pwHash", DeyeApi.sha256(pw))
            ed.apply()
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(btn.windowToken, 0)
            status.setTextColor(Color.DKGRAY)
            status.text = "Перевіряю…"
            btn.isEnabled = false
            scroll.post { scroll.smoothScrollTo(0, status.top) }
            Thread {
                val log = StringBuilder()
                var ok = false
                try {
                    val b = (pr.getString("base", DeyeApi.DEFAULT_BASE) ?: DeyeApi.DEFAULT_BASE).trimEnd('/')
                    val miss = mutableListOf<String>()
                    if (pr.getString("appId", "").isNullOrEmpty()) miss.add("AppId")
                    if (pr.getString("appSecret", "").isNullOrEmpty()) miss.add("AppSecret")
                    if (pr.getString("email", "").isNullOrEmpty()) miss.add("Email")
                    if (pr.getString("pwHash", "").isNullOrEmpty()) miss.add("Пароль")
                    if (miss.isNotEmpty()) throw ApiException("не заповнено: " + miss.joinToString(", "))
                    val tok = try {
                        DeyeApi.token(b, pr.getString("appId", "")!!, pr.getString("appSecret", "")!!,
                            pr.getString("email", "")!!, pr.getString("pwHash", "")!!)
                    } catch (e: Exception) {
                        throw ApiException("вхід у Deye Cloud не вдався: ${e.message}")
                    }
                    log.append("✓ Вхід у Deye Cloud\n")
                    pr.edit().putString("token", tok).putLong("tokenTime", System.currentTimeMillis()).apply()
                    var st = pr.getLong("stationId", 0L)
                    if (st == 0L) {
                        st = try { DeyeApi.firstStation(b, tok) } catch (e: Exception) {
                            throw ApiException("станцію не знайдено: ${e.message}")
                        }
                        pr.edit().putLong("stationId", st).apply()
                    }
                    log.append("✓ Станція $st\n")
                    val s = Updater.fetch(applicationContext)
                    Updater.save(applicationContext, s)
                    if (s.error != null) throw ApiException("дані: ${s.error}")
                    log.append("✓ Дані отримано: батарея ${s.soc?.toInt() ?: "?"}%\n")
                    ok = true
                    Updater.pushToWidgets(applicationContext, s)
                    Updater.schedulePeriodic(applicationContext)
                } catch (e: Throwable) {
                    log.append("✗ Помилка: ${e.message ?: e.javaClass.simpleName}\n")
                }
                runOnUiThread {
                    btn.isEnabled = true
                    preview.setImageBitmap(WidgetRenderer.render(Updater.cached(applicationContext)))
                    val st = pr.getLong("stationId", 0L)
                    if (st > 0) station.setText(st.toString())
                    if (!pr.getString("pwHash", "").isNullOrEmpty()) password.hint = "збережено (можна не вводити)"
                    status.setTextColor(if (ok) Color.rgb(30, 130, 40) else Color.rgb(200, 40, 40))
                    status.text = log.toString() +
                        if (ok) "Працює! Тепер додайте віджет на головний екран." else ""
                    scroll.post { scroll.smoothScrollTo(0, status.top) }
                }
            }.start()
        }
        root.addView(btn)
        root.addView(status)
        root.addView(TextView(this).apply {
            textSize = 14f
            text = "Як додати: довго натисніть на порожньому місці головного екрана → Віджети → " +
                "«Deye віджет». Торкніться віджета, щоб оновити. Самостійно він оновлюється " +
                "кожні 15 хвилин (Deye Cloud отримує дані від інвертора приблизно раз на 5 хв)."
        })

        scroll.addView(root)
        setContentView(scroll)
    }
}
