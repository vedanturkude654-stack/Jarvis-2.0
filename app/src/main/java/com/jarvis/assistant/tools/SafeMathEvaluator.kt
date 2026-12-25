package com.jarvis.assistant.tools

import kotlin.math.pow

/**
 * Pure Kotlin recursive-descent arithmetic evaluator supporting +, -, *, /, %, ^, and parentheses.
 * Zero scripting engine or eval calls — safe for offline voice calculations.
 */
object SafeMathEvaluator {

    fun evaluate(expression: String): Result<Double> {
        val cleaned = expression
            .trim()
            .replace("×", "*")
            .replace("÷", "/")
            .replace(",", "")
            .replace(Regex("\\s+"), "")
        if (cleaned.isBlank()) return Result.failure(IllegalArgumentException("empty expression"))
        if (cleaned.length > 120) return Result.failure(IllegalArgumentException("expression too long"))
        return runCatching {
            val parser = Parser(cleaned)
            val result = parser.parseExpression()
            if (!parser.isAtEnd()) throw IllegalArgumentException("unexpected token at ${parser.pos}")
            if (result.isNaN() || result.isInfinite()) throw IllegalArgumentException("math overflow")
            result
        }
    }

    private class Parser(private val s: String) {
        var pos: Int = 0

        fun isAtEnd(): Boolean = pos >= s.length

        private fun peek(): Char = s[pos]

        private fun consume(expected: Char): Boolean {
            if (!isAtEnd() && s[pos] == expected) {
                pos++
                return true
            }
            return false
        }

        fun parseExpression(): Double {
            var value = parseTerm()
            while (!isAtEnd()) {
                value = when {
                    consume('+') -> value + parseTerm()
                    consume('-') -> value - parseTerm()
                    else -> break
                }
            }
            return value
        }

        private fun parseTerm(): Double {
            var value = parsePower()
            while (!isAtEnd()) {
                value = when {
                    consume('*') -> value * parsePower()
                    consume('/') -> {
                        val divisor = parsePower()
                        if (divisor == 0.0) throw ArithmeticException("division by zero")
                        value / divisor
                    }
                    consume('%') -> {
                        val next = parsePower()
                        value % next
                    }
                    else -> break
                }
            }
            return value
        }

        private fun parsePower(): Double {
            val base = parseUnary()
            return if (consume('^')) base.pow(parsePower()) else base
        }

        private fun parseUnary(): Double = when {
            consume('+') -> parseUnary()
            consume('-') -> -parseUnary()
            else -> parsePrimary()
        }

        private fun parsePrimary(): Double {
            if (consume('(')) {
                val inner = parseExpression()
                if (!consume(')')) throw IllegalArgumentException("missing closing parenthesis")
                return inner
            }
            val start = pos
            var hasDot = false
            while (!isAtEnd()) {
                val c = peek()
                if (c.isDigit()) {
                    pos++
                } else if (c == '.' && !hasDot) {
                    hasDot = true
                    pos++
                } else {
                    break
                }
            }
            if (pos == start) throw IllegalArgumentException("expected number at $pos")
            return s.substring(start, pos).toDouble()
        }
    }
}
