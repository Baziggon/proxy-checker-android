package com.ejemplo.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.method.ScrollingMovementMethod
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * Программный UI отдельного приложения «Чекер прокси»:
 *  - Вставка любого количества прокси из буфера обмена или вручную в окно
 *  - Проверка HTTP и SOCKS5 без грабера и без ограничений по размеру списка
 *  - Окно «Гуды» с копированием в буфер и экспортом в .txt
 */
class Pantalla(private val actividad: Activity) {

    val c: Context = actividad
    val обработчик = Handler(Looper.getMainLooper())

    lateinit var корень: LinearLayout
    lateinit var полеВставкиПрокси: EditText
    lateinit var кнопкаВставитьИзБуфера: Button
    lateinit var кнопкаОчистить: Button
    lateinit var кнопкаПроверить: Button
    lateinit var статусЗагрузки: TextView
    lateinit var статусЧекера: TextView
    lateinit var списокПрокси: TextView
    lateinit var кнопкаКопироватьГуды: Button
    lateinit var кнопкаЭкспортПрокси: Button

    val загруженныеПрокси = mutableListOf<ПарсерПрокси.Proxy>()
    private val гудыСписок = mutableListOf<ChequeoProxies.Итог>()

    var режимПредпросмотра = false
    private var программноеИзменениеПоля = false
    private var обновлениеГудовЗапланировано = false

    private val задачаОбновленияГудов = Runnable {
        обновлениеГудовЗапланировано = false
        отрисоватьГуды()
    }

    fun создать(): View {
        корень = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#121212"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val шапка = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val заголовокПриложения = TextView(c).apply {
            text = "Чекер прокси (HTTP / SOCKS5)"
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
        }
        шапка.addView(заголовокПриложения)
        корень.addView(шапка)

        val scroll = ScrollView(c).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val layout = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        // Карточка 1: Вставка и проверка прокси
        val кардВвода = создатьКарточку()
        кардВвода.addView(создатьЗаголовок("Список прокси (из буфера обмена)"))

        статусЗагрузки = TextView(c).apply {
            text = "Загружено: 0 прокси (без лимита)"
            setTextColor(Color.parseColor("#BBBBBB"))
            textSize = 13f
        }
        статусЧекера = TextView(c).apply {
            text = "Чекер: готов (таймаут: 2.5с, 120 потоков)"
            setTextColor(Color.parseColor("#888888"))
            textSize = 13f
            setPadding(0, dp(4), 0, dp(10))
        }

        val рядБуфера = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        кнопкаВставитьИзБуфера = Button(c).apply {
            text = "Вставить из буфера"
            setBackgroundColor(Color.parseColor("#2979FF"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1.3f).apply {
                setMargins(0, 0, dp(6), 0)
            }
        }

        кнопкаОчистить = Button(c).apply {
            text = "Очистить"
            setBackgroundColor(Color.parseColor("#37474F"))
            setTextColor(Color.WHITE)
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 0.7f)
        }

        рядБуфера.addView(кнопкаВставитьИзБуфера)
        рядБуфера.addView(кнопкаОчистить)

        полеВставкиПрокси = EditText(c).apply {
            hint = "Вставьте сюда прокси (IP:PORT, по одному в строке) — сколько угодно"
            setHintTextColor(Color.parseColor("#555555"))
            setTextColor(Color.WHITE)
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setBackgroundColor(Color.parseColor("#1A1A1A"))
            setPadding(dp(8), dp(8), dp(8), dp(8))
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            isSingleLine = false
            isVerticalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130)).apply {
                topMargin = dp(8)
            }
            настроитьВнутреннийСкролл(this)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (программноеИзменениеПоля) return
                    режимПредпросмотра = false
                    загруженныеПрокси.clear()
                    val строк = s?.toString()?.lineSequence()?.count { it.isNotBlank() } ?: 0
                    статусЗагрузки.text = "В окне строк: $строк (нажмите «Проверить»)"
                }
            })
        }

        кнопкаПроверить = Button(c).apply {
            text = "Проверить"
            setBackgroundColor(Color.parseColor("#00C853"))
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)).apply {
                topMargin = dp(8)
            }
        }

        кардВвода.addView(статусЗагрузки)
        кардВвода.addView(статусЧекера)
        кардВвода.addView(рядБуфера)
        кардВвода.addView(полеВставкиПрокси)
        кардВвода.addView(кнопкаПроверить)
        layout.addView(кардВвода)

        // Карточка 2: Окно «Гуды»
        val кардГудов = создатьКарточку()
        val шапкаГудов = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val заголовокГудов = TextView(c).apply {
            text = "Гуды (рабочие)"
            setTextColor(Color.parseColor("#00E676"))
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        кнопкаКопироватьГуды = Button(c).apply {
            text = "Копировать"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#00897B"))
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(34)).apply { rightMargin = dp(4) }
            setOnClickListener { копироватьГудыВБуфер() }
        }

        кнопкаЭкспортПрокси = Button(c).apply {
            text = "Экспорт .txt"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E88E5"))
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(34))
            setOnClickListener { экспортироватьГудыВФайл() }
        }

        шапкаГудов.addView(заголовокГудов)
        шапкаГудов.addView(кнопкаКопироватьГуды)
        шапкаГудов.addView(кнопкаЭкспортПрокси)
        кардГудов.addView(шапкаГудов)

        списокПрокси = TextView(c).apply {
            text = "Здесь появятся рабочие прокси..."
            setTextColor(Color.parseColor("#CCCCCC"))
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackgroundColor(Color.parseColor("#151515"))
            isVerticalScrollBarEnabled = true
            movementMethod = ScrollingMovementMethod()
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(260)).apply {
                topMargin = dp(8)
            }
            настроитьВнутреннийСкролл(this)
        }
        кардГудов.addView(списокПрокси)
        layout.addView(кардГудов)

        scroll.addView(layout)
        корень.addView(scroll)
        return корень
    }

    fun установитьТекстОкнаБезопасно(текстДляОкна: String, предпросмотр: Boolean) {
        программноеИзменениеПоля = true
        режимПредпросмотра = предпросмотр
        try {
            полеВставкиПрокси.setText(текстДляОкна)
        } finally {
            программноеИзменениеПоля = false
        }
    }

    fun состояниеКнопкиПроверки(идёт: Boolean) {
        if (идёт) {
            кнопкаПроверить.text = "Остановить"
            кнопкаПроверить.setBackgroundColor(Color.parseColor("#B00020"))
        } else {
            кнопкаПроверить.text = "Проверить"
            кнопкаПроверить.setBackgroundColor(Color.parseColor("#00C853"))
        }
    }

    fun добавитьГуд(итог: ChequeoProxies.Итог) {
        гудыСписок.add(итог)
        планироватьОбновлениеГудов()
    }

    fun очиститьГуды() {
        обработчик.removeCallbacks(задачаОбновленияГудов)
        обновлениеГудовЗапланировано = false
        гудыСписок.clear()
        списокПрокси.text = "Проверка запущена..."
    }

    fun завершитьОбновлениеГудов() {
        обработчик.removeCallbacks(задачаОбновленияГудов)
        обновлениеГудовЗапланировано = false
        отрисоватьГуды()
    }

    private fun планироватьОбновлениеГудов() {
        if (обновлениеГудовЗапланировано) return
        обновлениеГудовЗапланировано = true
        обработчик.postDelayed(задачаОбновленияГудов, 150)
    }

    private fun отрисоватьГуды() {
        if (гудыСписок.isEmpty()) {
            списокПрокси.text = "Гудов пока нет."
            return
        }
        val всего = гудыСписок.size
        val заголовок = if (всего > 200) "Показаны последние 200 из $всего (копируются и сохраняются все):\n" else ""
        val lines = гудыСписок.takeLast(200).joinToString("\n") {
            "${it.proxy.host}:${it.proxy.puerto}  [${it.ms}мс]"
        }
        списокПрокси.text = заголовок + lines
    }

    private fun копироватьГудыВБуфер() {
        val чистыйСписок = гудыСписок.joinToString("\n") { "${it.proxy.host}:${it.proxy.puerto}" }
        if (чистыйСписок.isBlank()) {
            Toast.makeText(c, "Список рабочих прокси пуст", Toast.LENGTH_SHORT).show()
            return
        }
        val cm = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("Good Proxies", чистыйСписок)
        cm.setPrimaryClip(clip)
        Toast.makeText(c, "Скопировано ${гудыСписок.size} прокси", Toast.LENGTH_SHORT).show()
    }

    private fun экспортироватьГудыВФайл() {
        if (гудыСписок.isEmpty()) {
            Toast.makeText(c, "Гудов пока нет для экспорта", Toast.LENGTH_SHORT).show()
            return
        }
        val имяФайла = "good_proxies_${System.currentTimeMillis() / 1000}.txt"
        val контент = гудыСписок.joinToString("\n") { "${it.proxy.host}:${it.proxy.puerto}" }
        try {
            val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!publicDownloads.exists()) publicDownloads.mkdirs()
            val file = File(publicDownloads, имяФайла)
            file.writeText(контент)
            Toast.makeText(c, "Сохранено в Загрузки: ${file.name}", Toast.LENGTH_LONG).show()
        } catch (_: Exception) {
            try {
                val appDir = c.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: c.filesDir
                if (!appDir.exists()) appDir.mkdirs()
                val file = File(appDir, имяФайла)
                file.writeText(контент)
                Toast.makeText(c, "Сохранено: ${file.absolutePath}", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(c, "Ошибка сохранения: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun настроитьВнутреннийСкролл(view: View) {
        view.setOnTouchListener { v, event ->
            v.parent?.requestDisallowInterceptTouchEvent(true)
            val action = event.action and MotionEvent.ACTION_MASK
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.parent?.requestDisallowInterceptTouchEvent(false)
            }
            false
        }
    }

    private fun создатьКарточку(): LinearLayout {
        return LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
    }

    private fun создатьЗаголовок(текст: String): TextView {
        return TextView(c).apply {
            text = текст
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, 0, 0, dp(8))
        }
    }

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v.toFloat(),
        c.resources.displayMetrics
    ).toInt()
}
