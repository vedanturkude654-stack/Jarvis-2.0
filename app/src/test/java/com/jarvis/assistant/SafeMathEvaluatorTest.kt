package com.jarvis.assistant

import com.jarvis.assistant.tools.SafeMathEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafeMathEvaluatorTest {

    @Test
    fun evaluatesPrecedenceAndParentheses() {
        assertEquals(14.0, SafeMathEvaluator.evaluate("2 + 3 * 4").getOrThrow(), 1e-6)
        assertEquals(20.0, SafeMathEvaluator.evaluate("(2 + 3) * 4").getOrThrow(), 1e-6)
        assertEquals(1711.0, SafeMathEvaluator.evaluate("1450 * 1.18").getOrThrow(), 1e-6)
        assertEquals(8.0, SafeMathEvaluator.evaluate("2^3").getOrThrow(), 1e-6)
        assertEquals(5.0, SafeMathEvaluator.evaluate("10 ÷ 2").getOrThrow(), 1e-6)
        assertEquals(-3.0, SafeMathEvaluator.evaluate("-(1 + 2)").getOrThrow(), 1e-6)
    }

    @Test
    fun rejectsInvalidOrDivisionByZero() {
        assertTrue(SafeMathEvaluator.evaluate("10 / 0").isFailure)
        assertTrue(SafeMathEvaluator.evaluate("(2 + 3").isFailure)
        assertTrue(SafeMathEvaluator.evaluate("").isFailure)
        assertTrue(SafeMathEvaluator.evaluate("abc").isFailure)
    }
}
