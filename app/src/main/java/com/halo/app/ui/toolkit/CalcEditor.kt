package com.halo.app.ui.toolkit

import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.halo.app.data.toolkit.HaloCalcEngine

internal const val CALC_LIMIT = 180
private const val EDIT_LIMIT = 40

internal data class CalcEntry(val field: TextFieldValue = TextFieldValue(), val answer: String? = null)

/** Draft edits stay in the current adult or child workspace. Only Calculate writes the tape. */
internal data class CalcEditor(
    val entry: CalcEntry = CalcEntry(),
    val past: List<CalcEntry> = emptyList(),
    val future: List<CalcEntry> = emptyList(),
    val overLimit: Boolean = false,
) {
    val field get() = entry.field
    val text get() = field.text
    val answer get() = entry.answer

    fun calculationInput(retry: Boolean = false): String? {
        if (overLimit || text.isBlank()) return null
        val current = answer ?: return text.trim()
        if (retry) return text
        return calcRepeat(text)?.applyTo(current)
    }

    private fun snapshot() = entry.copy(field = field.copy(composition = null))
    private fun change(next: CalcEntry): CalcEditor {
        if (next.field.text.length > CALC_LIMIT) return copy(overLimit = true)
        if (entry == next) return copy(overLimit = false)
        return CalcEditor(next, (past + snapshot()).takeLast(EDIT_LIMIT))
    }

    fun undo() = if (past.isEmpty()) this else CalcEditor(past.last(), past.dropLast(1), future + snapshot())
    fun redo() = if (future.isEmpty()) this else CalcEditor(future.last(), past + snapshot(), future.dropLast(1))

    fun input(value: TextFieldValue): CalcEditor {
        if (value.text != text) return change(CalcEntry(value))
        // Selecting part of an evaluated expression means editing the original, not starting a new sum.
        val next = if (value.selection != field.selection) CalcEntry(value) else entry.copy(field = value)
        return copy(entry = next, overLimit = false)
    }

    fun replace(value: String) = change(CalcEntry(TextFieldValue(value, TextRange(value.length))))
    fun evaluated(value: String, expression: String = text) =
        change(CalcEntry(TextFieldValue(expression, TextRange(expression.length)), value))

    /** Use a tape value as the next operand when a calculation is unfinished. Completed expressions
     * remain one Undo away. A selected term may also be replaced without losing its neighbours. */
    fun useOperand(value: String): CalcEditor {
        if (answer != null) return replace(value)
        val previous = text.take(field.selection.min).trimEnd().lastOrNull()
        val filling = !field.selection.collapsed || previous != null && previous in "+-−×*÷/^("
        if (!filling) return replace(value)
        return insert(if (value.startsWith('-')) "($value)" else value)
    }

    private fun insert(token: String, cursor: Int = token.length): CalcEditor {
        val start = field.selection.min
        val value = text.replaceRange(start, field.selection.max, token)
        return change(CalcEntry(TextFieldValue(value, TextRange(start + cursor))))
    }

    fun erase(): CalcEditor {
        if (!field.selection.collapsed) return insert("")
        val end = field.selection.start
        if (end == 0) return this
        var start = Character.offsetByCodePoints(text, end, -1)
        val through = if (text[start] == '(' && text.getOrNull(end) == ')') end + 1 else end
        if (through != end) {
            val prefix = text.take(start).takeLastWhile { it.isLetter() }
            if (prefix in setOf("sqrt", "sin", "cos", "tan", "abs", "exp", "ln", "log")) start -= prefix.length
        }
        return change(CalcEntry(TextFieldValue(text.removeRange(start, through), TextRange(start))))
    }

    val canClose get() = field.selection.collapsed && text.getOrNull(field.selection.start) == ')'

    fun key(token: String): CalcEditor {
        val result = answer
        if (token.endsWith("(")) {
            val inside = result ?: text.substring(field.selection.min, field.selection.max)
            val group = token + inside + ")"
            val cursor = if (inside.isEmpty()) token.length else group.length
            return if (result != null) replace(group) else insert(group, cursor)
        }
        if (token == ")" && canClose) {
            return input(field.copy(selection = TextRange(field.selection.start + 1)))
        }
        if (result == null) {
            if (field.selection.collapsed) {
                val caret = field.selection.start
                val previous = text.getOrNull(caret - 1)
                // Correct a pending operator with one tap. Preserve a minus introducing a signed operand.
                if ((token in setOf("+", "×", "÷", "^") || token == "−" && previous == '+') &&
                    (caret == text.length || canClose) && previous != null && previous in "+-−×*÷/^" &&
                    caret > 1 && text[caret - 2] !in "+-−×*÷/^(eE") {
                    return change(CalcEntry(TextFieldValue(text.replaceRange(caret - 1, caret, token), TextRange(caret))))
                }
                if (token == ".") {
                    val left = text.take(caret).takeLastWhile { it.isDigit() || it in ".," }
                    val right = text.drop(caret).takeWhile { it.isDigit() || it in ".," }
                    if ((left + right).any { it in ".," }) return this
                    if (left.isEmpty()) return insert("0.")
                }
            }
            return insert(token)
        }
        return when (token) {
            "+", "−", "×", "÷", "%", "^" ->
                replace(if (result.startsWith("-") && token == "^") "($result)^" else result + token)
            "." -> replace("0.")
            else -> replace(token)
        }
    }

    companion object {
        // The current draft survives rotation. Never put the full undo stack in the Android state bundle.
        val Saver = listSaver<CalcEditor, Any>(
            save = { listOf(it.text, it.field.selection.start, it.field.selection.end, it.answer.orEmpty()) },
            restore = { CalcEditor(CalcEntry(TextFieldValue(it[0] as String,
                TextRange(it[1] as Int, it[2] as Int)), (it[3] as String).ifEmpty { null })) }
        )
    }
}

internal fun calcPreview(text: String): String? {
    if (text.isBlank() || text.length > CALC_LIMIT || text.trim().replace(',', '.').toBigDecimalOrNull() != null) return null
    return try { HaloCalcEngine.display(HaloCalcEngine.calculate(text).result) }
    catch (_: IllegalArgumentException) { null }
    catch (_: ArithmeticException) { null }
}
