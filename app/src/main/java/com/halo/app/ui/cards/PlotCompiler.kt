package com.halo.app.ui.cards

import kotlin.math.*

/** A small, closed arithmetic subset of JS. No JS engine, dynamic calls or host capabilities. */
internal const val SAMPLE_PLOT = "function plot(x, a) {\n  return a * Math.sin(x);\n}"
internal const val MAX_PLOT_SOURCE = 1024
internal class PlotError(val offset: Int) : IllegalArgumentException()

private enum class Op { CONST, X, A, B, NEG, ADD, SUB, MUL, DIV, SIN, COS, ABS, SQRT, EXP, LOG, POW, MIN, MAX }
private data class Instruction(val op: Op, val value: Double = 0.0)

internal class PlotProgram private constructor(
    private val code: List<Instruction>,
    val parameters: Int,
    val spec: PlotSpec,
) {
    companion object {
        fun compile(source: String): PlotProgram {
            if (source.length > MAX_PLOT_SOURCE) throw PlotError(MAX_PLOT_SOURCE)
            val spec = PlotSpec.parse(source)
            val compiler = Compiler(source, spec.start)
            val instructions = compiler.compile()
            if (compiler.parameters < spec.requiredParameters) throw PlotError(spec.start)
            return PlotProgram(instructions, compiler.parameters, spec)
        }
    }

    /** At most 128 instructions per sample. Undefined values break the line. */
    fun sample(x: Double, a: Double, b: Double): Double? {
        val stack = DoubleArray(code.size)
        var n = 0
        for ((op, value) in code) {
            when (op) {
                Op.CONST -> stack[n++] = value
                Op.X -> stack[n++] = x
                Op.A -> stack[n++] = a
                Op.B -> stack[n++] = b
                Op.NEG -> stack[n - 1] = -stack[n - 1]
                Op.SIN -> stack[n - 1] = sin(stack[n - 1])
                Op.COS -> stack[n - 1] = cos(stack[n - 1])
                Op.ABS -> stack[n - 1] = abs(stack[n - 1])
                Op.SQRT -> stack[n - 1] = sqrt(stack[n - 1])
                Op.EXP -> stack[n - 1] = exp(stack[n - 1])
                Op.LOG -> stack[n - 1] = ln(stack[n - 1])
                else -> {
                    val right = stack[--n]
                    val left = stack[n - 1]
                    stack[n - 1] = when (op) {
                        Op.ADD -> left + right
                        Op.SUB -> left - right
                        Op.MUL -> left * right
                        Op.DIV -> left / right
                        Op.POW -> left.pow(right)
                        Op.MIN -> min(left, right)
                        Op.MAX -> max(left, right)
                        else -> error("Unexpected operator")
                    }
                }
            }
            if (!stack[n - 1].isFinite()) return null
        }
        return stack.first().takeIf { abs(it) <= 1e100 }
    }

}

private val token = Regex("""[A-Za-z_$][A-Za-z_0-9$]*|(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?|--|\+\+|\S""")
private val functions = mapOf("sin" to Op.SIN, "cos" to Op.COS, "abs" to Op.ABS, "sqrt" to Op.SQRT,
    "exp" to Op.EXP, "log" to Op.LOG, "pow" to Op.POW, "min" to Op.MIN, "max" to Op.MAX)

private class Compiler(private val source: String, private var cursor: Int) {
    private val code = mutableListOf<Instruction>()
    private var next = ""
    var parameters = 0
        private set

    private fun fail(): Nothing = throw PlotError(cursor)
    private fun advance() {
        cursor += next.length
        while (cursor < source.length && source[cursor] in " \r\n\t") cursor++
        next = token.matchAt(source, cursor)?.value ?: if (cursor == source.length) "" else fail()
    }
    private fun take(s: String): Boolean {
        if (next != s) return false
        advance()
        return true
    }
    private fun expect(s: String) { if (!take(s)) fail() }
    private fun emit(op: Op, value: Double = 0.0) {
        if (code.size >= 128) fail()
        code += Instruction(op, value)
    }

    fun compile(): List<Instruction> {
        advance()
        expect("function"); expect("plot"); expect("("); expect("x")
        if (take(",")) {
            expect("a")
            parameters = 1
            if (take(",")) { expect("b"); parameters++ }
        }
        expect(")"); expect("{")
        val returnEnd = cursor + "return".length
        expect("return")
        if (source.substring(returnEnd, cursor).any { it == '\n' || it == '\r' }) fail()
        expression(0)
        take(";")
        expect("}")
        if (next.isNotEmpty()) fail()
        return code
    }

    private fun expression(depth: Int, precedence: Int = 0) {
        if (depth >= 24) fail()
        when {
            take("-") -> { expression(depth + 1, 3); emit(Op.NEG) }
            take("(") -> { expression(depth + 1); expect(")") }
            take("x") -> emit(Op.X)
            parameters >= 1 && take("a") -> emit(Op.A)
            parameters >= 2 && take("b") -> emit(Op.B)
            take("Math") -> {
                expect(".")
                if (take("PI")) emit(Op.CONST, PI)
                else {
                    val fn = functions[next] ?: fail()
                    advance(); expect("("); expression(depth + 1)
                    if (fn == Op.POW || fn == Op.MIN || fn == Op.MAX) {
                        expect(","); expression(depth + 1)
                    }
                    expect(")"); emit(fn)
                }
            }
            else -> {
                val value = next.takeIf { it.firstOrNull()?.isDigit() == true }?.toDoubleOrNull()
                    ?.takeIf(Double::isFinite) ?: fail()
                advance()
                emit(Op.CONST, value)
            }
        }
        while (true) {
            val op = when (next) {
                "+" -> Op.ADD
                "-" -> Op.SUB
                "*" -> Op.MUL
                "/" -> Op.DIV
                else -> return
            }
            val level = if (op == Op.ADD || op == Op.SUB) 1 else 2
            if (level <= precedence) return
            advance()
            expression(depth + 1, level)
            emit(op)
        }
    }
}
