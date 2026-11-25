package com.ejemplo.app

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/**
 * Проверка прокси по сырым сокетам (HTTP и SOCKS5) без ограничений на размер списка.
 *
 * Прокси считается «гудом» (рабочим), если:
 *   - соединение установилось без зависания;
 *   - прокси вернул HTTP 200 на проверочный запрос;
 *   - в теле ответа содержится корректный публичный IP, отличающийся от нашего прямого IP.
 */
class ChequeoProxies(
    private val lista: List<ПарсерПрокси.Proxy>,
    private val urlPrueba: String = "http://api.ipify.org",
    private val hilos: Int = 120,
    private val timeoutMs: Int = 2500
) {

    enum class Estado(val etiqueta: String) {
        VALIDO("гуд"),
        НЕ_ОТВЕЧАЕТ("не отвечает"),
        БЕЗ_ПОДМЕНЫ("не подменяет IP"),
        ОШИБКА("ошибка")
    }

    data class Итог(
        val proxy: ПарсерПрокси.Proxy,
        val estado: Estado,
        val ms: Long,
        val ip: String?,
        val причина: String = ""
    )

    interface Слушатель {
        fun промежуточно(итог: Итог, сделано: Int, всего: Int, гудов: Int, бэдов: Int)
        fun готово(validos: List<Итог>)
    }

    private val стоп = AtomicBoolean(false)
    private val индекс = AtomicInteger(0)
    private val сделано = AtomicInteger(0)
    private val гудов = AtomicInteger(0)
    private val бэдов = AtomicInteger(0)
    private val validos = ConcurrentLinkedQueue<Итог>()

    private val свойIp = AtomicReference<String?>(null)

    fun остановить() {
        стоп.set(true)
    }

    fun старт(слушатель: Слушатель) {
        стоп.set(false)
        val всего = lista.size
        if (всего == 0) {
            слушатель.готово(emptyList())
            return
        }

        Thread {
            runCatching { свойIp.set(узнатьСвойIp()) }
        }.apply { isDaemon = true }.start()

        val потоков = hilos.coerceIn(1, 250).coerceAtMost(всего)
        val пул = Executors.newFixedThreadPool(потоков)
        val таймаут = timeoutMs.coerceIn(1500, 4000)

        repeat(потоков) {
            пул.execute {
                while (!стоп.get()) {
                    val i = индекс.getAndIncrement()
                    if (i >= всего) break
                    val proxy = lista[i]
                    val итог = проверитьОдин(proxy, таймаут)

                    val n = сделано.incrementAndGet()
                    if (итог.estado == Estado.VALIDO) {
                        гудов.incrementAndGet()
                        validos.add(итог)
                        runCatching {
                            слушатель.промежуточно(итог, n, всего, гудов.get(), бэдов.get())
                        }
                    } else {
                        бэдов.incrementAndGet()
                        if (n % 20 == 0 || n == всего) {
                            runCatching {
                                слушатель.промежуточно(итог, n, всего, гудов.get(), бэдов.get())
                            }
                        }
                    }
                }
            }
        }

        Thread {
            пул.shutdown()
            try {
                while (!пул.awaitTermination(5, TimeUnit.MINUTES)) {
                    if (стоп.get()) {
                        пул.shutdownNow()
                        break
                    }
                }
            } catch (_: InterruptedException) {
                пул.shutdownNow()
            }
            runCatching {
                val готовые = validos.toList().sortedBy { it.ms }
                слушатель.готово(готовые)
            }
        }.apply { isDaemon = true; name = "checker-waiter" }.start()
    }

    private fun проверитьОдин(proxy: ПарсерПрокси.Proxy, таймаут: Int): Итог {
        val старт = System.currentTimeMillis()
        val sSocks = proxy.puerto in listOf(1080, 1081, 1085, 9050, 4145)
        val targetUrl = urlPrueba.trim().ifEmpty { "http://api.ipify.org/" }

        var ответ: СыройОтвет?
        if (sSocks) {
            ответ = проверитьSocks5(proxy, "api.ipify.org", 80, таймаут)
            if (ответ == null) ответ = проверитьHttp(proxy, targetUrl, таймаут)
        } else {
            ответ = проверитьHttp(proxy, targetUrl, таймаут)
            if (ответ == null && proxy.puerto !in listOf(80, 8080, 3128, 8888, 8000)) {
                ответ = проверитьSocks5(proxy, "api.ipify.org", 80, таймаут)
            }
        }

        val мс = (System.currentTimeMillis() - старт).coerceAtLeast(1L)
        return сделатьИтог(proxy, ответ, мс)
    }

    private data class СыройОтвет(val код: Int, val ip: String?, val инфо: String)

    private fun сделатьИтог(proxy: ПарсерПрокси.Proxy, r: СыройОтвет?, мс: Long): Итог {
        if (r == null) {
            return Итог(proxy, Estado.НЕ_ОТВЕЧАЕТ, мс, null, "нет ответа")
        }
        if (r.код !in 200..299) {
            return Итог(proxy, Estado.ОШИБКА, мс, null, "HTTP ${r.код}")
        }
        if (r.ip == null) {
            return Итог(proxy, Estado.БЕЗ_ПОДМЕНЫ, мс, null, "в ответе нет IP")
        }
        val наш = свойIp.get()
        if (наш != null && r.ip == наш) {
            return Итог(proxy, Estado.БЕЗ_ПОДМЕНЫ, мс, r.ip, "тот же IP, что у нас")
        }
        return Итог(proxy, Estado.VALIDO, мс, r.ip, "IP " + r.ip)
    }

    private fun проверитьHttp(proxy: ПарсерПрокси.Proxy, probeUrl: String, таймаут: Int): СыройОтвет? {
        var сокет: Socket? = null
        return try {
            val (хост, _, _) = разобрать(probeUrl)
            val urlСлеш = if (probeUrl.substringAfter("://").contains("/")) probeUrl else "$probeUrl/"

            сокет = Socket()
            сокет.connect(InetSocketAddress(proxy.host, proxy.puerto), таймаут)
            сокет.soTimeout = таймаут

            val выход = BufferedOutputStream(сокет.getOutputStream())
            val вход = BufferedInputStream(сокет.getInputStream())

            val запрос = "GET $urlСлеш HTTP/1.1\r\n" +
                "Host: $хост\r\n" +
                "User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64)\r\n" +
                "Accept: */*\r\n" +
                "Connection: close\r\n\r\n"

            выход.write(запрос.toByteArray(Charsets.ISO_8859_1))
            выход.flush()

            val ответ = читатьОтвет(вход)
            if (ответ.isEmpty()) return null

            val код = КОД_HTTP.find(ответ)?.groupValues?.get(1)?.toIntOrNull() ?: return null
            val ip = ipИз(ответ)
            СыройОтвет(код, ip, "HTTP $код")
        } catch (_: Exception) {
            null
        } finally {
            runCatching { сокет?.close() }
        }
    }

    private fun проверитьSocks5(
        proxy: ПарсерПрокси.Proxy,
        targetHost: String,
        targetPort: Int,
        таймаут: Int
    ): СыройОтвет? {
        var сокет: Socket? = null
        return try {
            сокет = Socket()
            сокет.connect(InetSocketAddress(proxy.host, proxy.puerto), таймаут)
            сокет.soTimeout = таймаут

            val выход = BufferedOutputStream(сокет.getOutputStream())
            val вход = BufferedInputStream(сокет.getInputStream())

            выход.write(byteArrayOf(0x05, 0x01, 0x00))
            выход.flush()

            val ver = вход.read()
            val method = вход.read()
            if (ver != 0x05 || method != 0x00) return null

            val hostBytes = targetHost.toByteArray(Charsets.US_ASCII)
            val bos = ByteArrayOutputStream()
            bos.write(byteArrayOf(0x05, 0x01, 0x00, 0x03))
            bos.write(hostBytes.size)
            bos.write(hostBytes)
            bos.write(targetPort shr 8)
            bos.write(targetPort and 0xFF)
            выход.write(bos.toByteArray())
            выход.flush()

            val repVer = вход.read()
            val repCmd = вход.read()
            вход.read() // RSV
            val repAtyp = вход.read()
            if (repVer != 0x05 || repCmd != 0x00) return null

            when (repAtyp) {
                0x01 -> repeat(4 + 2) { вход.read() }
                0x03 -> {
                    val len = вход.read()
                    if (len < 0) return null
                    repeat(len + 2) { вход.read() }
                }
                0x04 -> repeat(16 + 2) { вход.read() }
                else -> return null
            }

            val запрос = "GET / HTTP/1.1\r\n" +
                "Host: $targetHost\r\n" +
                "User-Agent: Mozilla/5.0 (Windows NT 10.0; Win64; x64)\r\n" +
                "Accept: */*\r\n" +
                "Connection: close\r\n\r\n"
            выход.write(запрос.toByteArray(Charsets.ISO_8859_1))
            выход.flush()

            val ответ = читатьОтвет(вход)
            if (ответ.isEmpty()) return null

            val код = КОД_HTTP.find(ответ)?.groupValues?.get(1)?.toIntOrNull() ?: 200
            val ip = ipИз(ответ)
            СыройОтвет(код, ip, "SOCKS5 $код")
        } catch (_: Exception) {
            null
        } finally {
            runCatching { сокет?.close() }
        }
    }

    private fun читатьОтвет(вход: BufferedInputStream): String {
        val буфер = ByteArray(2048)
        val sb = StringBuilder()
        var заголовкиПрочитаны = false
        var длинаТела = -1
        var конецЗаголовков = -1

        while (sb.length < 8192) {
            val n = try { вход.read(буфер) } catch (_: Exception) { -1 }
            if (n <= 0) break
            sb.append(String(буфер, 0, n, Charsets.ISO_8859_1))

            if (!заголовкиПрочитаны) {
                val idx = sb.indexOf("\r\n\r\n")
                if (idx >= 0) {
                    заголовкиПрочитаны = true
                    конецЗаголовков = idx + 4
                    val заголовки = sb.substring(0, idx)
                    val clMatch = CONTENT_LENGTH.find(заголовки)
                    if (clMatch != null) {
                        длинаТела = clMatch.groupValues[1].toIntOrNull() ?: -1
                    }
                }
            }

            if (заголовкиПрочитаны) {
                val текущееТело = sb.length - конецЗаголовков
                if (длинаТела >= 0 && текущееТело >= длинаТела) break
                val тело = sb.substring(конецЗаголовков)
                if (ipИз(тело) != null) break
            }
        }
        return sb.toString()
    }

    private fun узнатьСвойIp(): String? {
        val адреса = listOf("http://api.ipify.org/", "http://checkip.amazonaws.com/")
        for (адрес in адреса) {
            var сокет: Socket? = null
            try {
                val (хост, порт, _) = разобрать(адрес)
                сокет = Socket()
                сокет.connect(InetSocketAddress(хост, порт), 4000)
                сокет.soTimeout = 4000
                val вых = BufferedOutputStream(сокет.getOutputStream())
                val вх = BufferedInputStream(сокет.getInputStream())
                val req = "GET / HTTP/1.1\r\nHost: $хост\r\nConnection: close\r\n\r\n"
                вых.write(req.toByteArray(Charsets.ISO_8859_1))
                вых.flush()
                val ответ = читатьОтвет(вх)
                val ip = ipИз(ответ)
                if (ip != null) return ip
            } catch (_: Exception) {
            } finally {
                runCatching { сокет?.close() }
            }
        }
        return null
    }

    private fun ipИз(текст: String): String? {
        val чистое = if (текст.contains("\r\n\r\n")) текст.substringAfter("\r\n\r\n") else текст
        val найден = IP_ШАБЛОН.find(чистое)?.value ?: IP_ШАБЛОН.find(текст)?.value
        return найден?.takeIf { адресОК(it) }
    }

    private fun адресОК(строка: String): Boolean {
        val части = строка.split('.')
        return части.size == 4 && части.all { (it.toIntOrNull() ?: 999) in 0..255 }
    }

    private fun разобрать(url: String): Triple<String, Int, Boolean> {
        val tls = url.startsWith("https", ignoreCase = true)
        val после = url.substringAfter("://").substringBefore('/')
        val хост = после.substringBefore(':').ifEmpty { "api.ipify.org" }
        val порт = после.substringAfter(':', "").toIntOrNull() ?: if (tls) 443 else 80
        return Triple(хост, порт, tls)
    }

    companion object {
        private val КОД_HTTP = Regex("""HTTP/\d(?:\.\d)?\s+(\d{3})""")
        private val CONTENT_LENGTH = Regex("""(?i)content-length:\s*(\d+)""")
        private val IP_ШАБЛОН = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    }
}
