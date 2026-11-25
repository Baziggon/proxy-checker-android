package com.ejemplo.app

/**
 * Быстрый потоковый парсер прокси из буфера обмена и текста без ограничений по количеству.
 * Поддерживает форматы:
 *  - ip:port, host:port
 *  - http://ip:port, https://ip:port, socks4://ip:port, socks5://ip:port
 *  - user:pass@ip:port, ip:port:user:pass
 *  - ip port (разделение пробелом или табуляцией)
 */
object ПарсерПрокси {

    data class Proxy(val host: String, val puerto: Int) {
        val texto: String get() = "$host:$puerto"
    }

    private val РАЗДЕЛИТЕЛИ = Regex("[\\s,;\"'<>\\[\\]{}()]+")
    private val ПРЕФИКС_СХЕМЫ = Regex("^(https?|socks[45]|socks)://", RegexOption.IGNORE_CASE)
    private val ДОМЕН = Regex(
        "^[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?(\\.[a-zA-Z0-9]([a-zA-Z0-9-]*[a-zA-Z0-9])?)+$"
    )

    fun parsear(texto: String): List<Proxy> {
        if (texto.isBlank()) return emptyList()
        val salida = LinkedHashSet<Proxy>()
        val токеныСтроки = ArrayList<String>(8)

        for (строка in texto.lineSequence()) {
            if (строка.isBlank()) continue
            токеныСтроки.clear()
            for (кусок in строка.split(РАЗДЕЛИТЕЛИ)) {
                if (кусок.isNotBlank()) токеныСтроки.add(кусок)
            }
            var i = 0
            while (i < токеныСтроки.size) {
                val токен = токеныСтроки[i]
                val готовый = parsearUno(токен)
                if (готовый != null) {
                    salida.add(готовый)
                    i++
                    continue
                }
                // Поддержка формата "IP порт" через пробел/табуляцию
                if (i + 1 < токеныСтроки.size) {
                    val возможныйIp = токен.trim('.', ',', ';', '"', '\'')
                    if (esIpv4(возможныйIp)) {
                        val порт = токеныСтроки[i + 1].trim('.', ',', ';', '"', '\'').toIntOrNull()
                        if (порт != null && порт in 1..65535) {
                            salida.add(Proxy(возможныйIp, порт))
                            i += 2
                            continue
                        }
                    }
                }
                i++
            }
        }
        return salida.toList()
    }

    private fun parsearUno(bruto: String): Proxy? {
        var t = bruto.trim()
        if (t.isEmpty() || t.length > 300) return null
        t = t.replace(ПРЕФИКС_СХЕМЫ, "")
        t = t.substringBefore('/').substringBefore('?')
        if (t.contains('@')) t = t.substringAfterLast('@')

        val первыйДвоеточие = t.indexOf(':')
        if (первыйДвоеточие <= 0) return null
        val host = t.substring(0, первыйДвоеточие).trim()
        if (!hostValido(host)) return null

        val остаток = t.substring(первыйДвоеточие + 1)
        val второйДвоеточие = остаток.indexOf(':')
        val портТекст = (if (второйДвоеточие >= 0) остаток.substring(0, второйДвоеточие) else остаток).trim()
        val puerto = портТекст.toIntOrNull() ?: return null
        if (puerto !in 1..65535) return null

        return Proxy(host, puerto)
    }

    private fun esIpv4(texto: String): Boolean {
        if (texto.length < 7 || texto.length > 15) return false
        var точек = 0
        for (ch in texto) {
            if (ch == '.') точек++
            else if (ch !in '0'..'9') return false
        }
        if (точек != 3) return false
        return ipv4ОктетыОк(texto)
    }

    private fun ipv4ОктетыОк(host: String): Boolean {
        val октеты = host.split('.')
        return октеты.size == 4 && октеты.all { it.isNotEmpty() && (it.toIntOrNull() ?: -1) in 0..255 }
    }

    private fun hostValido(host: String): Boolean {
        if (host.isEmpty() || host.length > 253) return false
        if (esIpv4(host)) return true
        return ДОМЕН.matches(host)
    }
}
