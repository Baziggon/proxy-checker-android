package com.ejemplo.app

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * Диспетчер фоновой проверки прокси (без грабера и сторонних модулей).
 */
class Моторы(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())

    var наЧекерПрогресс: ((проверено: Int, всего: Int, гудов: Int, бэдов: Int) -> Unit)? = null
    var наНовыйГуд: ((ChequeoProxies.Итог) -> Unit)? = null
    var наКонецЧекера: ((List<ChequeoProxies.Итог>) -> Unit)? = null

    val валидные = mutableListOf<ChequeoProxies.Итог>()

    @Volatile
    private var идётЧекер = false

    @Volatile
    private var чекер: ChequeoProxies? = null

    fun идётПроверка(): Boolean = идётЧекер

    fun стартЧекер(список: List<ПарсерПрокси.Proxy>) {
        if (идётЧекер) {
            стопПроверку()
        }
        if (список.isEmpty()) {
            наКонецЧекера?.invoke(emptyList())
            return
        }

        идётЧекер = true
        валидные.clear()

        СервисАтаки.запустить(context)

        val chk = ChequeoProxies(
            lista = список,
            urlPrueba = "http://api.ipify.org",
            hilos = 120,
            timeoutMs = 2500
        )
        чекер = chk

        chk.старт(object : ChequeoProxies.Слушатель {
            override fun промежуточно(
                итог: ChequeoProxies.Итог,
                сделано: Int,
                всего: Int,
                гудов: Int,
                бэдов: Int
            ) {
                handler.post {
                    if (чекер !== chk) return@post
                    if (итог.estado == ChequeoProxies.Estado.VALIDO) {
                        валидные.add(итог)
                        наНовыйГуд?.invoke(итог)
                    }
                    наЧекерПрогресс?.invoke(сделано, всего, гудов, бэдов)
                }
            }

            override fun готово(validos: List<ChequeoProxies.Итог>) {
                handler.post {
                    if (чекер !== chk) return@post
                    идётЧекер = false
                    чекер = null
                    СервисАтаки.остановить(context)
                    наКонецЧекера?.invoke(validos)
                }
            }
        })
    }

    fun стопПроверку() {
        чекер?.остановить()
        чекер = null
        идётЧекер = false
        СервисАтаки.остановить(context)
    }
}
