package com.resq.emergency.domain.assistant

/**
 * Tiny JSON reader for the bundled knowledge base, so the engine has no Android or library
 * dependency and the real asset can be tested on a plain JVM.
 * Returns Map<String, Any?>, List<Any?>, String, Double, Boolean or null. Throws IllegalArgumentException.
 */
object MiniJson {
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value()
        p.ws()
        require(p.i == text.length) { "Trailing data at ${p.i}" }
        return v
    }

    private class Parser(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun peek(): Char { require(i < s.length) { "Unexpected end" }; return s[i] }
        fun expect(c: Char) { require(peek() == c) { "Expected '$c' at $i" }; i++ }

        fun value(): Any? {
            ws()
            return when (val c = peek()) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("Bad char '$c' at $i")
            }
        }

        fun lit(word: String, v: Any?): Any? {
            require(s.startsWith(word, i)) { "Bad literal at $i" }
            i += word.length
            return v
        }

        fun num(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDoubleOrNull() ?: throw IllegalArgumentException("Bad number at $start")
        }

        fun str(): String {
            expect('"')
            val sb = StringBuilder()
            while (true) {
                val c = peek(); i++
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        val e = peek(); i++
                        when (e) {
                            '"', '\\', '/' -> sb.append(e)
                            'n' -> sb.append('\n'); 't' -> sb.append('\t'); 'r' -> sb.append('\r')
                            'b' -> sb.append('\b'); 'f' -> sb.append('\u000C')
                            'u' -> {
                                require(i + 4 <= s.length) { "Bad escape" }
                                sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4
                            }
                            else -> throw IllegalArgumentException("Bad escape at $i")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        fun arr(): List<Any?> {
            expect('[')
            val out = mutableListOf<Any?>()
            ws()
            if (peek() == ']') { i++; return out }
            while (true) {
                out += value(); ws()
                if (peek() == ',') { i++; continue }
                expect(']'); return out
            }
        }

        fun obj(): Map<String, Any?> {
            expect('{')
            val out = linkedMapOf<String, Any?>()
            ws()
            if (peek() == '}') { i++; return out }
            while (true) {
                ws(); val k = str(); ws(); expect(':')
                out[k] = value(); ws()
                if (peek() == ',') { i++; continue }
                expect('}'); return out
            }
        }
    }
}
