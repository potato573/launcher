package io.github.potato573.aura.search

import kotlin.math.abs
import kotlin.math.pow

/**
 * Sums typed into the search box: + - × ÷ % ^ and brackets, with a comma or a dot as the
 * decimal mark. Returns null for anything that is not clearly a sum (a plain number, a name).
 */
object Calculator {

    fun evaluate(input: String): Double? {
        val text = input.trim()
            .replace('×', '*').replace('x', '*').replace('X', '*').replace('÷', '/')
            .replace(',', '.').replace(" ", "")
        if (text.isEmpty() || text.length > 120) return null
        if (text.none { it in "+-*/%^" } || text.none { it.isDigit() }) return null
        if (text.any { !(it.isDigit() || it in "+-*/%^().") }) return null
        // A lone signed number is not a sum.
        if (text.trimStart('-', '+').none { it in "+-*/%^" }) return null
        return try {
            val p = Parser(text)
            val v = p.expr()
            if (p.pos != text.length || v.isNaN() || v.isInfinite()) null else v
        } catch (e: IllegalStateException) {
            null
        }
    }

    /** Result as people write it: no trailing ".0", at most 10 significant decimals. */
    fun format(v: Double): String {
        if (abs(v - Math.rint(v)) < 1e-9 && abs(v) < 1e15) return Math.rint(v).toLong().toString()
        return java.math.BigDecimal(v).round(java.math.MathContext(12)).stripTrailingZeros().toPlainString()
    }

    private class Parser(val s: String) {
        var pos = 0

        fun expr(): Double {
            var v = term()
            while (pos < s.length) {
                when (s[pos]) {
                    '+' -> { pos++; v += term() }
                    '-' -> { pos++; v -= term() }
                    else -> return v
                }
            }
            return v
        }

        fun term(): Double {
            var v = power()
            while (pos < s.length) {
                when (s[pos]) {
                    '*' -> { pos++; v *= power() }
                    '/' -> { pos++; val d = power(); check(d != 0.0); v /= d }
                    '%' -> {
                        pos++
                        // "50%" alone means a percentage; "7%3" is the remainder.
                        if (pos < s.length && (s[pos].isDigit() || s[pos] == '(' || s[pos] == '.')) {
                            val d = power(); check(d != 0.0); v %= d
                        } else {
                            v /= 100.0
                        }
                    }
                    else -> return v
                }
            }
            return v
        }

        fun power(): Double {
            val base = unary()
            if (pos < s.length && s[pos] == '^') {
                pos++
                return base.pow(power())
            }
            return base
        }

        fun unary(): Double {
            check(pos < s.length)
            if (s[pos] == '-') { pos++; return -unary() }
            if (s[pos] == '+') { pos++; return unary() }
            return atom()
        }

        fun atom(): Double {
            check(pos < s.length)
            if (s[pos] == '(') {
                pos++
                val v = expr()
                check(pos < s.length && s[pos] == ')')
                pos++
                return v
            }
            val start = pos
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            check(pos > start)
            return s.substring(start, pos).toDoubleOrNull() ?: error("bad number")
        }
    }
}
