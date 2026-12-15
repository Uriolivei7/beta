package com.example

import java.util.concurrent.ConcurrentHashMap

/**
 * Convierte un subtítulo ASS a WebVTT limpio para el reproductor de CloudStream.
 * media3 no entiende los dibujos vectoriales (\p1 -> "m 0 0 l 205 0 ...") ni
 * la mayoría de los override tags, y los muestra como texto. Aquí se eliminan
 * esos bloques y se conserva solo el diálogo, con {anN} para la posición
 * (que CloudStream sí respeta) e <i>/<b> para cursiva/negrita.
 */
object AssVtt {
    val cache = ConcurrentHashMap<String, String>()

    private fun timeMs(s: String): Long? {
        val p = s.trim().split(":")
        if (p.size != 3) return null
        val h = p[0].toLongOrNull() ?: return null
        val m = p[1].toLongOrNull() ?: return null
        val sec = p[2].toDoubleOrNull() ?: return null
        return (h * 3600 + m * 60) * 1000L + (sec * 1000).toLong()
    }

    private fun fmt(ms: Long): String {
        val h = ms / 3_600_000L
        val m = (ms % 3_600_000L) / 60_000L
        val s = (ms % 60_000L) / 1000L
        val milli = ms % 1000L
        return "%02d:%02d:%02d.%03d".format(h, m, s, milli)
    }

    private fun posToAn(x: Double, y: Double): Int {
        val col = if (x < 426) 1 else if (x < 853) 2 else 3
        val row = if (y < 240) 0 else if (y < 480) 3 else 6
        return (row + col).coerceIn(1, 9)
    }

    fun convert(ass: String): String {
        if (!ass.contains("Dialogue:")) return ass
        val cues = ArrayList<Triple<Long, Long, Pair<String, Int>>>()
        for (line in ass.lines()) {
            if (!line.startsWith("Dialogue:")) continue
            val parts = line.split(",", limit = 10)
            if (parts.size < 10) continue
            val start = timeMs(parts[1]) ?: continue
            val end = timeMs(parts[2]) ?: continue
            var raw = parts[9]
            var an = 2
            var italic = false
            var bold = false

            // Bloque de dibujo: {\p1}m 0 0 l 205 0 ... -> eliminar por completo
            if (raw.contains("\\p1")) {
                raw = raw.replace(Regex("""\{[^{}]*\\p1[^{}]*\}[^{}]*"""), "")
            }
            val anMatch = Regex("""\\an([1-9])""").find(raw)
            if (anMatch != null) an = anMatch.groupValues[1].toInt()
            if (anMatch == null) {
                val posMatch = Regex("""\\pos\(([^,]+),([^)]+)\)""").find(raw)
                val x = posMatch?.groupValues?.get(1)?.trim()?.toDoubleOrNull()
                val y = posMatch?.groupValues?.get(2)?.trim()?.toDoubleOrNull()
                if (x != null && y != null) an = posToAn(x, y)
            }
            if (Regex("""\\i1""").containsMatchIn(raw)) italic = true
            if (Regex("""\\b1""").containsMatchIn(raw)) bold = true

            // Quitar todos los override tags restantes y comandos de dibujo sueltos
            raw = raw.replace(Regex("""\{[^{}]*\}"""), "")
            raw = raw.replace(Regex("""\bm\s+[-\d.]+(?:\s+[-\d.]+)+.*"""), "")
            raw = raw.replace("\\N", "\n").replace("\\n", "\n").replace("\\h", " ")
            raw = raw.trim()
            if (raw.isBlank()) continue

            var text = raw
            if (italic) text = "<i>$text</i>"
            if (bold) text = "<b>$text</b>"
            cues.add(Triple(start, end, Pair(text, an)))
        }
        val sb = StringBuilder("WEBVTT\n\n")
        for ((s, e, cue) in cues.sortedBy { it.first }) {
            // El fixSubtitleAlignment de CloudStream a veces imprime {anN}
            // como texto literal. Usamos cue settings VTT estándar: la fila
            // (arriba/medio/abajo) según el numpad ASS y la alineación.
            val row = when (cue.second) {
                1, 2, 3 -> "line:0%"
                4, 5, 6 -> "line:50%"
                else -> "line:100%"
            }
            val col = when (cue.second) {
                1, 4, 7 -> " align:start"
                3, 6, 9 -> " align:end"
                else -> ""
            }
            sb.append(fmt(s)).append(" --> ").append(fmt(e))
                .append(' ').append(row).append(col).append('\n')
                .append(cue.first).append("\n\n")
        }
        return sb.toString()
    }
}
