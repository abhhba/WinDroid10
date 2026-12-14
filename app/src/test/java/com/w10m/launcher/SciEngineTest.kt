package com.w10m.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class SciEngineTest {
    private fun run(vararg keys: String): String {
        val e = SciEngine()
        for (k in keys) when (k) {
            "+", "−", "×", "÷" -> e.operator(k)
            "^" -> e.operator("^"); "mod" -> e.operator("m")
            "(" -> e.open(); ")" -> e.close(); "=" -> e.equals(); "." -> e.dot(); "±" -> e.negate()
            "sin", "cos", "tan", "x²", "√", "n!", "log", "ln", "10ˣ" -> e.function(k)
            "π" -> e.pi()
            else -> k.forEach { e.digit(it) }
        }
        return e.entry
    }

    @Test fun precedence() = assertEquals("14", run("2", "+", "3", "×", "4", "="))
    @Test fun parentheses() = assertEquals("20", run("(", "2", "+", "3", ")", "×", "4", "="))
    @Test fun power() = assertEquals("512", run("2", "^", "3", "^", "2", "="))   // right-associative
    @Test fun sinDegrees() = assertEquals("0.5", run("30", "sin"))
    @Test fun sin180() = assertEquals("0", run("180", "sin"))
    @Test fun factorial() = assertEquals("120", run("5", "n!"))
    @Test fun mod() = assertEquals("1", run("10", "mod", "3", "="))
    @Test fun log() = assertEquals("3", run("1000", "log"))
    @Test fun unclosed() = assertEquals("9", run("(", "1", "+", "2", "×", "4", "="))
    @Test fun runningTotal() = assertEquals("5", run("2", "+", "3", "−"))
    @Test fun divideByZero() {
        val e = SciEngine(); e.digit('1'); e.operator("÷"); e.digit('0'); e.equals()
        assertEquals(true, e.error)
    }
}
