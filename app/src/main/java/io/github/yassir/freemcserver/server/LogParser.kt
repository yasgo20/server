package io.github.yassir.freemcserver.server

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

object LogParser {
    private val ansiRegex = Regex("\u001B\\[([0-9;]*)m")
    private val doneRegex = Regex("""Done \([0-9.,]+s\)!""")
    // Strict anchored pattern: requires bracketed log prefix(es) followed immediately by the player name
    // so chat messages like "<Player> Foo joined the game" never match.
    private val joinRegex = Regex("""^(?:\[[^\]]+\]\s*)+:\s+([.A-Za-z0-9_]{1,20}) joined the game\s*$""")
    private val leaveRegex = Regex("""^(?:\[[^\]]+\]\s*)+:\s+([.A-Za-z0-9_]{1,20}) left the game\s*$""")
    private val tpsRegex = Regex("""TPS from last 1m, 5m, 15m:\s*\*?([0-9.]+)""")

    fun isServerReadyLine(line: String): Boolean = doneRegex.containsMatchIn(stripCodes(line))

    fun parseJoinedPlayer(line: String): String? = joinRegex.matchEntire(stripCodes(line).trim())?.groupValues?.getOrNull(1)

    fun parseLeftPlayer(line: String): String? = leaveRegex.matchEntire(stripCodes(line).trim())?.groupValues?.getOrNull(1)

    fun parseTpsFromOutput(output: String): Float? {
        val clean = stripCodes(output)
        val match = tpsRegex.find(clean) ?: return null
        return match.groupValues.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 20f)
    }

    fun stripCodes(line: String): String {
        return line
            .replace(ansiRegex, "")
            .replace(Regex("§[0-9a-fk-orA-FK-OR]"), "")
    }

    fun toAnnotatedString(line: String, defaultColor: Color): AnnotatedString {
        return buildAnnotatedString {
            var currentColor = when {
                line.contains("ERROR", ignoreCase = true) || line.contains("FATAL", ignoreCase = true) ->
                    Color(0xFFF87171)
                line.contains("WARN", ignoreCase = true) -> Color(0xFFFBBF24)
                else -> defaultColor
            }
            var bold = false
            var italic = false
            var underline = false
            var i = 0
            val textBuffer = StringBuilder()

            fun flush() {
                if (textBuffer.isNotEmpty()) {
                    pushStyle(
                        SpanStyle(
                            color = currentColor,
                            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                            textDecoration = if (underline) TextDecoration.Underline else TextDecoration.None
                        )
                    )
                    append(textBuffer.toString())
                    pop()
                    textBuffer.clear()
                }
            }

            while (i < line.length) {
                val c = line[i]
                if (c == '\u001B' && i + 1 < line.length && line[i + 1] == '[') {
                    val mEnd = line.indexOf('m', i + 2)
                    if (mEnd != -1) {
                        flush()
                        val codes = line.substring(i + 2, mEnd).split(';').mapNotNull { it.toIntOrNull() }
                        if (codes.isEmpty() || 0 in codes) {
                            currentColor = defaultColor
                            bold = false
                            italic = false
                            underline = false
                        }
                        for (code in codes) {
                            when (code) {
                                1 -> bold = true
                                3 -> italic = true
                                4 -> underline = true
                                30 -> currentColor = Color(0xFF475569)
                                31 -> currentColor = Color(0xFFEF4444)
                                32 -> currentColor = Color(0xFF22C55E)
                                33 -> currentColor = Color(0xFFEAB308)
                                34 -> currentColor = Color(0xFF3B82F6)
                                35 -> currentColor = Color(0xFFA855F7)
                                36 -> currentColor = Color(0xFF06B6D4)
                                37 -> currentColor = Color(0xFFE2E8F0)
                                90 -> currentColor = Color(0xFF94A3B8)
                                91 -> currentColor = Color(0xFFF87171)
                                92 -> currentColor = Color(0xFF4ADE80)
                                93 -> currentColor = Color(0xFFFACC15)
                                94 -> currentColor = Color(0xFF60A5FA)
                                95 -> currentColor = Color(0xFFC084FC)
                                96 -> currentColor = Color(0xFF22D3EE)
                                97 -> currentColor = Color.White
                            }
                        }
                        i = mEnd + 1
                        continue
                    }
                } else if (c == '§' && i + 1 < line.length) {
                    val code = line[i + 1].lowercaseChar()
                    flush()
                    when (code) {
                        '0' -> currentColor = Color(0xFF334155)
                        '1' -> currentColor = Color(0xFF2563EB)
                        '2' -> currentColor = Color(0xFF16A34A)
                        '3' -> currentColor = Color(0xFF0891B2)
                        '4' -> currentColor = Color(0xFFDC2626)
                        '5' -> currentColor = Color(0xFF9333EA)
                        '6' -> currentColor = Color(0xFFD97706)
                        '7' -> currentColor = Color(0xFF94A3B8)
                        '8' -> currentColor = Color(0xFF64748B)
                        '9' -> currentColor = Color(0xFF60A5FA)
                        'a' -> currentColor = Color(0xFF4ADE80)
                        'b' -> currentColor = Color(0xFF22D3EE)
                        'c' -> currentColor = Color(0xFFF87171)
                        'd' -> currentColor = Color(0xFFE879F9)
                        'e' -> currentColor = Color(0xFFFACC15)
                        'f' -> currentColor = Color.White
                        'l' -> bold = true
                        'o' -> italic = true
                        'n' -> underline = true
                        'r' -> {
                            currentColor = defaultColor
                            bold = false
                            italic = false
                            underline = false
                        }
                    }
                    i += 2
                    continue
                }
                textBuffer.append(c)
                i++
            }
            flush()
        }
    }
}
