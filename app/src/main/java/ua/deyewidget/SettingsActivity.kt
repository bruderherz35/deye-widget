package ua.deyewidget

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.RadioButton
import android.widget.RadioGroup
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
                    when (s.offGrid) {
                        null -> log.append("⚠ Стан мережі визначити не вдалося, сповіщення про світло не працюватимуть (${pr.getString("gridDiag", "")})\n")
                        true -> log.append("✓ Мережа: світла зараз немає\n")
                        false -> log.append("✓ Мережа: світло є\n")
                    }
                    if (s.offGrid != null && pr.getString("gridState", "").isNullOrEmpty()) {
                        pr.edit().putString("gridState", if (s.offGrid) "off" else "on")
                            .putLong("gridSince", System.currentTimeMillis()).apply()
                    }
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
                "«Deye віджет». Торкніться віджета, щоб оновити. Deye Cloud отримує дані від " +
                "інвертора приблизно раз на 5 хв, тому сповіщення може прийти із запізненням до 10 хв."
        })

        // ---------- power notifications ----------
        root.addView(header("🔔 Сповіщення про світло"))
        root.addView(CheckBox(this).apply {
            text = "Повідомляти, коли світло зникає і з'являється"
            isChecked = pr.getBoolean("notifyEnabled", true)
            setOnCheckedChangeListener { _, on ->
                pr.edit().putBoolean("notifyEnabled", on).apply()
                if (on) askNotifyPermission()
            }
        })
        root.addView(soundRow("Коли світло зникає (сумна мелодія)", "soundOff", Sounds.SAD, REQ_OFF))
        root.addView(soundRow("Коли світло з'являється (весела мелодія)", "soundOn", Sounds.HAPPY, REQ_ON))
        root.addView(CheckBox(this).apply {
            text = "Грати мелодію навіть у беззвучному режимі (як будильник)"
            isChecked = pr.getBoolean("soundLoud", false)
            setOnCheckedChangeListener { _, on -> pr.edit().putBoolean("soundLoud", on).apply() }
        })

        root.addView(label("Як часто перевіряти"))
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        for (m in intArrayOf(5, 10, 15)) {
            group.addView(RadioButton(this).apply {
                id = 1000 + m
                text = "$m хв   "
                isChecked = Updater.intervalMin(this@SettingsActivity) == m
            })
        }
        group.setOnCheckedChangeListener { _, checkedId ->
            pr.edit().putInt("intervalMin", checkedId - 1000).apply()
            Updater.scheduleNext(applicationContext)
        }
        root.addView(group)

        root.addView(Button(this).apply {
            text = "Перевірити: показати тестові сповіщення"
            setOnClickListener {
                askNotifyPermission()
                val ctx = applicationContext
                Thread {
                    val s = Updater.cached(ctx)
                    Notifier.gridChanged(ctx, true, s, 0L)
                    Thread.sleep(1500)
                    Notifier.gridChanged(ctx, false, s, 0L)
                }.start()
            }
        })
        root.addView(Button(this).apply {
            text = "Дозволити роботу у фоні (без обмежень батареї)"
            setOnClickListener { askBatteryExemption(true) }
        })

        root.addView(header("👆 Натискання на віджет"))
        root.addView(TextView(this).apply {
            textSize = 14f
            text = "Кнопка ⟳ у кутку віджета оновлює дані. Натискання на решту віджета відкриває застосунок:"
        })
        val openBtn = Button(this).apply { isAllCaps = false }
        fun refreshOpenBtn() {
            openBtn.text = "Відкривати: " + Updater.appLabel(this, Updater.openPackage(this))
        }
        refreshOpenBtn()
        openBtn.setOnClickListener {
            val deye = Updater.detectDeyeApp(this)
            val opts = mutableListOf<Pair<String, String>>()
            if (deye != null) opts.add(deye to Updater.appLabel(this, deye) + " (офіційний)")
            opts.add(packageName to "Deye віджет (ці налаштування)")
            opts.add("" to "Інший застосунок…")
            AlertDialog.Builder(this)
                .setTitle("Що відкривати при натисканні")
                .setItems(opts.map { it.second }.toTypedArray()) { _, which ->
                    val pkg = opts[which].first
                    if (pkg.isNotEmpty()) {
                        pr.edit().putString("openPkg", pkg).apply()
                        refreshOpenBtn()
                        Updater.pushToWidgets(applicationContext, Updater.cached(applicationContext))
                    } else {
                        val apps = Updater.launchableApps(this).filter { it.first != packageName }
                        AlertDialog.Builder(this)
                            .setTitle("Виберіть застосунок")
                            .setItems(apps.map { it.second }.toTypedArray()) { _, i ->
                                pr.edit().putString("openPkg", apps[i].first).apply()
                                refreshOpenBtn()
                                Updater.pushToWidgets(applicationContext, Updater.cached(applicationContext))
                            }
                            .show()
                    }
                }
                .show()
        }
        root.addView(openBtn)

        root.addView(header("🛠 Діагностика"))
        root.addView(Button(this).apply {
            text = "Журнал перевірок"
            setOnClickListener {
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Журнал перевірок")
                    .setMessage(Updater.journal(this@SettingsActivity))
                    .setPositiveButton("Закрити", null)
                    .show()
            }
        })
        root.addView(Button(this).apply {
            text = "Дані інвертора (для налагодження)"
            setOnClickListener {
                val txt = try {
                    val j = org.json.JSONObject(pr.getString("lastPoints", "{}") ?: "{}")
                    val keys = j.keys().asSequence().toList()
                        .sortedWith(compareBy({ !it.lowercase().contains("grid") }, { it }))
                    "Мережа: ${pr.getString("gridDiag", "—")}\n\n" +
                        if (keys.isEmpty()) "Даних інвертора ще немає. Натисніть «Зберегти й перевірити»."
                        else keys.joinToString("\n") { "$it = ${j.optString(it)}" }
                } catch (e: Exception) { e.toString() }
                AlertDialog.Builder(this@SettingsActivity)
                    .setTitle("Дані інвертора")
                    .setMessage(txt)
                    .setPositiveButton("Закрити", null)
                    .show()
            }
        })
        if (pr.getBoolean("notifyEnabled", true)) {
            askNotifyPermission()
            askBatteryExemption(false)
        }

        scroll.addView(root)
        setContentView(scroll)
    }

    private val soundButtons = HashMap<String, Button>()

    private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun header(t: String) = TextView(this).apply {
        text = t; textSize = 18f; setTypeface(typeface, Typeface.BOLD)
        setPadding(0, px(28), 0, px(4))
    }

    private fun label(t: String) = TextView(this).apply {
        text = t; textSize = 14f; setPadding(0, px(14), 0, 0)
    }

    private fun soundRow(title: String, prefKey: String, choices: List<Sounds.Choice>, req: Int): LinearLayout {
        val pr = Updater.prefs(this)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(label(title))
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val pick = Button(this).apply {
            isAllCaps = false
            text = "🎵 " + Sounds.title(this@SettingsActivity, pr.getString(prefKey, choices[0].key)!!)
        }
        soundButtons[prefKey] = pick
        pick.setOnClickListener {
            val items = choices.map { it.title } + listOf("Мелодія з телефону…", "Без звуку")
            AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(items.toTypedArray()) { _, which ->
                    when {
                        which < choices.size -> {
                            setSound(prefKey, choices[which].key)
                            Sounds.play(this, choices[which].key, false, block = false)
                        }
                        which == choices.size -> {
                            val i = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, title)
                                .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                            try { startActivityForResult(i, req) } catch (_: Exception) { }
                        }
                        else -> setSound(prefKey, Sounds.NONE)
                    }
                }
                .show()
        }
        val play = Button(this).apply {
            text = "▶"
            setOnClickListener {
                Sounds.play(this@SettingsActivity, pr.getString(prefKey, choices[0].key)!!,
                    pr.getBoolean("soundLoud", false), block = false)
            }
        }
        row.addView(pick, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(play, LinearLayout.LayoutParams(px(64), ViewGroup.LayoutParams.WRAP_CONTENT))
        col.addView(row)
        return col
    }

    private fun setSound(prefKey: String, key: String) {
        Updater.prefs(this).edit().putString(prefKey, key).apply()
        soundButtons[prefKey]?.text = "🎵 " + Sounds.title(this, key)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        @Suppress("DEPRECATION")
        val uri: Uri = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI) ?: return
        when (requestCode) {
            REQ_OFF -> setSound("soundOff", "uri:$uri")
            REQ_ON -> setSound("soundOn", "uri:$uri")
        }
    }

    private fun askNotifyPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 7)
        }
    }

    private fun askBatteryExemption(force: Boolean) {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            if (force) AlertDialog.Builder(this).setMessage("Вже дозволено: застосунок працює у фоні без обмежень.")
                .setPositiveButton("OK", null).show()
            return
        }
        val pr = Updater.prefs(this)
        if (!force && pr.getBoolean("askedBattery", false)) return
        pr.edit().putBoolean("askedBattery", true).apply()
        try {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
            try { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) { }
        }
    }

    companion object {
        private const val REQ_OFF = 21
        private const val REQ_ON = 22
    }
}
