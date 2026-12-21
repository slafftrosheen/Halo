package com.halo.app.ui.toolkit

import com.halo.app.data.notebook.NotebookNote
import com.halo.app.data.toolkit.CalcUnit
import com.halo.app.data.toolkit.CalcUnitKind
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.data.workspace.WorkspaceAiAccess
import com.halo.app.data.workspace.WorkspaceMediaAiPolicy

/** Freeze exactly the selected rows or conversion before the user edits its Library title. */
internal data class CalcLibraryDraft(val title: String, val body: String, val calculations: Int? = null)

internal const val CALC_TITLE_LIMIT = 80

internal fun validCalcTitle(title: String) = title.isNotBlank() && title.length <= CALC_TITLE_LIMIT &&
    title.none(Char::isISOControl)

/** Run inside the existing workspace handoff transaction so a failed exclusion cannot publish a note. */
internal suspend fun CalcLibraryDraft.keepNote(
    name: String, exclude: Boolean, policy: WorkspaceMediaAiPolicy,
    create: suspend (body: String, title: String) -> NotebookNote,
): NotebookNote {
    require(validCalcTitle(name) && body.isNotBlank())
    val note = create(body, name.trim())
    check(note.title == name.trim() && note.body == body)
    if (exclude) {
        policy.setAccess(note.id, WorkspaceAiAccess.EXCLUDE_FROM_AI)
        check(policy.access(note.id) == WorkspaceAiAccess.EXCLUDE_FROM_AI)
    }
    return note
}

private fun resultTitle(input: String, suffix: String): String {
    val text = input.replace(Regex("""\s+"""), " ").trim()
    val end = suffix.take(CALC_TITLE_LIMIT - 1).trimEnd(Char::isHighSurrogate)
    val room = CALC_TITLE_LIMIT - end.length
    val prefix = if (text.length <= room) text else
        text.take(room - 1).trimEnd { it.isHighSurrogate() || it.isWhitespace() } + "…"
    return prefix + end
}

internal fun calcHistoryDraft(lines: List<CalcHistoryLine>, tapeLabel: String): CalcLibraryDraft {
    val newest = lines.first()
    val prefix = if (lines.size == 1) "" else "$tapeLabel · "
    val title = resultTitle(prefix + newest.input, " = ${newest.value}")
    val body = lines.asReversed().joinToString("\n") { "${it.input} = ${it.value}" }
    return CalcLibraryDraft(title, body, lines.size)
}

internal fun calcConversionDraft(
    input: String, from: CalcUnit, to: CalcUnit, operand: String, quantity: String,
    appliedRate: String?, rateSource: String?,
): CalcLibraryDraft? {
    // A prior result must never inherit a newer rate or be relabeled with different units.
    if (from == to || from.kind != to.kind) return null
    if (from.kind == CalcUnitKind.CURRENCY) {
        if (appliedRate.isNullOrBlank() || rateSource.isNullOrBlank()) return null
    } else if (appliedRate != null || rateSource != null) return null
    val result = runCatching { HaloCalcEngine.convert(input, from, to, appliedRate) }.getOrNull() ?: return null
    if (calcOperand(result) != operand) return null
    val amount = HaloCalcEngine.calculate(input).result
    val title = resultTitle("$quantity · ${HaloCalcEngine.display(amount)} ${from.symbol}",
        " → ${HaloCalcEngine.display(result)} ${to.symbol}")
    val body = buildString {
        append("${calcOperand(amount)} ${from.symbol} = $operand ${to.symbol}")
        if (input.trim().replace(',', '.') != calcOperand(amount)) append("\n${input.trim()} = ${calcOperand(amount)}")
        if (appliedRate != null) append("\n$rateSource · 1 ${from.symbol} = $appliedRate ${to.symbol}")
    }
    return CalcLibraryDraft(title, body)
}
