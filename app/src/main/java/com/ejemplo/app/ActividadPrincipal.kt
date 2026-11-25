package com.ejemplo.app

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Toast

/**
 * Главная активность отдельного приложения «Чекер прокси».
 * Работает со списками прокси любого размера из буфера обмена или окна ввода.
 */
class ActividadPrincipal : Activity() {

    private lateinit var pantalla: Pantalla
    private lateinit var моторы: Моторы

    @Volatile
    private var идётРазбор = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        pantalla = Pantalla(this)
        setContentView(pantalla.создать())

        моторы = Моторы(this)

        pantalla.кнопкаВставитьИзБуфера.setOnClickListener {
            вставитьИзБуфераВПамятьИОкно(автостарт = false)
        }

        pantalla.кнопкаОчистить.setOnClickListener {
            if (моторы.идётПроверка()) {
                моторы.стопПроверку()
                pantalla.состояниеКнопкиПроверки(false)
            }
            pantalla.загруженныеПрокси.clear()
            pantalla.установитьТекстОкнаБезопасно("", предпросмотр = false)
            pantalla.статусЗагрузки.text = "Загружено: 0 прокси (без лимита)"
            pantalla.статусЧекера.text = "Чекер: готов (таймаут: 2.5с, 120 потоков)"
        }

        pantalla.кнопкаПроверить.setOnClickListener {
            if (моторы.идётПроверка()) {
                моторы.стопПроверку()
                pantalla.состояниеКнопкиПроверки(false)
                pantalla.завершитьОбновлениеГудов()
                pantalla.статусЧекера.text = "Остановлено. Рабочих: ${моторы.валидные.size}"
                return@setOnClickListener
            }
            if (идётРазбор) return@setOnClickListener

            // Если в памяти уже есть список из буфера и окно не переписывали вручную — проверяем сразу
            if (pantalla.загруженныеПрокси.isNotEmpty() && pantalla.режимПредпросмотра) {
                запуститьПроверку(pantalla.загруженныеПрокси.toList())
                return@setOnClickListener
            }

            val текстОкна = pantalla.полеВставкиПрокси.text.toString()
            if (текстОкна.isBlank()) {
                вставитьИзБуфераВПамятьИОкно(автостарт = true)
                return@setOnClickListener
            }

            // Парсим текст окна в фоне, чтобы не блокировать UI при вставке десятков тысяч строк
            идётРазбор = true
            pantalla.статусЗагрузки.text = "Разбираю список из окна..."
            Thread {
                val список = ПарсерПрокси.parsear(текстОкна)
                pantalla.обработчик.post {
                    идётРазбор = false
                    if (isFinishing || isDestroyed) return@post
                    if (список.isEmpty()) {
                        Toast.makeText(this, "Не найдено прокси формата IP:PORT", Toast.LENGTH_SHORT).show()
                        pantalla.статусЗагрузки.text = "Найдено прокси: 0"
                        return@post
                    }
                    pantalla.загруженныеПрокси.clear()
                    pantalla.загруженныеПрокси.addAll(список)
                    pantalla.статусЗагрузки.text = "Загружено: ${список.size} прокси"
                    запуститьПроверку(список)
                }
            }.apply { isDaemon = true; name = "proxy-parse-window" }.start()
        }

        моторы.наЧекерПрогресс = { проверено, всего, гудов, бэдов ->
            pantalla.статусЧекера.text = "Чекер: $проверено/$всего (гудов: $гудов, бэдов: $бэдов)"
        }

        моторы.наНовыйГуд = { итог ->
            pantalla.добавитьГуд(итог)
        }

        моторы.наКонецЧекера = {
            pantalla.состояниеКнопкиПроверки(false)
            pantalla.завершитьОбновлениеГудов()
            pantalla.статусЧекера.text = "Проверка окончена. Рабочих: ${моторы.валидные.size}"
        }
    }

    private fun вставитьИзБуфераВПамятьИОкно(автостарт: Boolean) {
        if (идётРазбор) return
        val текст = прочитатьБуферОбмена()
        if (текст.isBlank()) {
            Toast.makeText(this, "Буфер обмена пуст", Toast.LENGTH_SHORT).show()
            return
        }

        идётРазбор = true
        pantalla.статусЗагрузки.text = "Читаю буфер обмена..."

        Thread {
            val список = ПарсерПрокси.parsear(текст)
            val этоОгромныйСписок = текст.length > 25_000
            val текстДляОкна = if (этоОгромныйСписок) {
                сформироватьПредпросмотр(список)
            } else {
                текст
            }

            pantalla.обработчик.post {
                идётРазбор = false
                if (isFinishing || isDestroyed) return@post
                if (список.isEmpty()) {
                    Toast.makeText(this, "В буфере не найдено прокси (IP:PORT)", Toast.LENGTH_SHORT).show()
                    pantalla.статусЗагрузки.text = "Найдено в буфере: 0 прокси"
                    return@post
                }

                pantalla.загруженныеПрокси.clear()
                pantalla.загруженныеПрокси.addAll(список)
                pantalla.установитьТекстОкнаБезопасно(текстДляОкна, предпросмотр = этоОгромныйСписок)
                pantalla.статусЗагрузки.text = "Загружено из буфера: ${список.size} прокси"

                if (автостарт) {
                    запуститьПроверку(список)
                }
            }
        }.apply { isDaemon = true; name = "proxy-parse-clipboard" }.start()
    }

    private fun сформироватьПредпросмотр(список: List<ПарсерПрокси.Proxy>): String {
        val превьюСтрок = 200
        val sb = StringBuilder()
        val показать = список.take(превьюСтрок)
        for (p in показать) {
            sb.append(p.texto).append('\n')
        }
        if (список.size > превьюСтрок) {
            sb.append("... ещё ${список.size - превьюСтрок} прокси (всего загружено: ${список.size})")
        }
        return sb.toString()
    }

    private fun запуститьПроверку(список: List<ПарсерПрокси.Proxy>) {
        pantalla.очиститьГуды()
        pantalla.состояниеКнопкиПроверки(true)
        pantalla.статусЧекера.text = "Чекер: 0/${список.size} (гудов: 0, бэдов: 0)"
        моторы.стартЧекер(список)
    }

    private fun прочитатьБуферОбмена(): String {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        val sb = StringBuilder()
        for (i in 0 until clip.itemCount) {
            val itemText = clip.getItemAt(i).coerceToText(this)?.toString()
            if (!itemText.isNullOrEmpty()) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(itemText)
            }
        }
        return sb.toString()
    }

    override fun onDestroy() {
        моторы.стопПроверку()
        super.onDestroy()
    }
}
