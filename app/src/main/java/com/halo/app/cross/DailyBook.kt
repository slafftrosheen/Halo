package com.halo.app.cross

import android.util.AtomicFile
import java.io.File
import java.math.BigDecimal
import java.time.LocalDate
import java.time.YearMonth
import java.util.Currency
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class BookKind { HABIT, ITEM, EXPENSE }
internal data class Move(val date: LocalDate, val place: String)
internal data class BookRow(val id: String, val kind: BookKind, val title: String, val day: LocalDate,
    val category: String = "", val currency: String = "", val amount: String = "",
    val checks: Set<LocalDate> = emptySet(), val moves: List<Move> = emptyList(), val receipt: String = "")

internal data class BookState(val version: String = "empty", val rows: List<BookRow> = emptyList()) {
    fun breakdown(month: YearMonth): Map<String, Map<String, BigDecimal>> =
        rows.filter { it.kind == BookKind.EXPENSE && YearMonth.from(it.day) == month }
            .groupBy { it.currency }.toSortedMap().mapValues { (_, rows) ->
                rows.groupBy { it.category }.mapValues { (_, items) -> items.sumOf { it.amount.toBigDecimal() } }
            }

    fun apply(change: BookEdit, today: LocalDate, next: String): BookState {
        require(change.day <= today && change.day.year >= 1900)
        val row = rows.firstOrNull { it.id == change.id }
        fun field(text: String): String = text.trim().also {
            require(it.length in 1..96 && it.none { c -> c.isISOControl() || c in '\u202A'..'\u202E' || c in '\u2066'..'\u2069' })
        }
        val update = when (change.action) {
            BookAction.HABIT, BookAction.ITEM, BookAction.EXPENSE -> {
                require(change.id.isEmpty() && rows.size < 3000)
                val kind = BookKind.valueOf(change.action.name)
                val title = field(change.title)
                require(kind == BookKind.EXPENSE || rows.none { it.kind == kind && it.title.equals(title,true) })
                val new = BookRow(next,kind,title,change.day)
                when (kind) {
                    BookKind.HABIT -> new
                    BookKind.ITEM -> new.copy(moves = listOf(Move(change.day,field(change.place))))
                    BookKind.EXPENSE -> {
                        require(change.receipt.isEmpty() || (change.receipt.matches(Regex("[0-9a-f]{64}")) &&
                            (change.allowDuplicate || rows.none { it.receipt == change.receipt })))
                        val code = Currency.getInstance(change.currency.uppercase())
                        require(code.defaultFractionDigits in 0..4)
                        val amount = change.amount.replace(',','.')
                        require(amount.matches(Regex("[0-9]{1,10}(\\.[0-9]{1,4})?")))
                        val value = amount.toBigDecimal().setScale(code.defaultFractionDigits, java.math.RoundingMode.UNNECESSARY)
                        require(value.signum() > 0)
                        new.copy(currency = code.currencyCode, amount = value.toPlainString(), category = field(change.category), receipt = change.receipt)
                    }
                }
            }
            BookAction.CHECK, BookAction.UNCHECK -> {
                require(row != null && row.kind == BookKind.HABIT && change.day >= row.day)
                val checks = if (change.action == BookAction.CHECK) row.checks + change.day else row.checks - change.day
                if (checks == row.checks) return this
                row.copy(checks = checks)
            }
            BookAction.MOVE -> {
                require(row != null && row.kind == BookKind.ITEM && change.day >= row.moves.last().date)
                val place = field(change.place)
                if (place == row.moves.last().place) return this
                row.copy(moves = row.moves + Move(change.day,place))
            }
            BookAction.UNDO_MOVE -> {
                require(row != null && row.kind == BookKind.ITEM && row.moves.size > 1)
                row.copy(moves = row.moves.dropLast(1))
            }
            BookAction.REMOVE -> {
                require(row != null)
                return BookState(next, rows - row)
            }
        }
        return BookState(next, listOf(update) + rows.filterNot { it.id == update.id })
    }
}

internal enum class BookAction { HABIT, ITEM, EXPENSE, CHECK, UNCHECK, MOVE, UNDO_MOVE, REMOVE }
internal data class BookEdit(val action: BookAction, val day: LocalDate, val id: String = "",
    val title: String = "", val place: String = "", val amount: String = "", val currency: String = "", val category: String = "",
    val receipt: String = "", val allowDuplicate: Boolean = false)

internal fun receiptKey(text: String): String {
    val normalized = text.trim().replace(Regex("\\s+")," ").lowercase()
    if (normalized.isEmpty()) return ""
    return java.security.MessageDigest.getInstance("SHA-256").digest(normalized.encodeToByteArray())
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2,'0') }
}

internal data class ReceiptGuess(val amount: String, val currency: String)
internal fun receiptGuess(text: String): ReceiptGuess {
    val total = Regex("""(?iu)\b(total|amount due|итого|к оплате|kopā|summa|razem|suma)\b""")
    val price = Regex("""(?<![\d.,])(\d{1,10}[.,]\d{2})(?!\d)""")
    val candidates = text.take(20000).lines().mapNotNull { line ->
        price.findAll(line).lastOrNull()?.let { line to it.value }
    }
    val amount = candidates.lastOrNull { total.containsMatchIn(it.first) }?.second
        ?: candidates.singleOrNull()?.second.orEmpty()
    val currency = Regex("""(?i)\b(EUR|USD|GBP|PLN|RUB|CHF|CAD|JPY)\b|€|£|₽|zł""").findAll(text.take(20000))
        .map { when(val token = it.value.uppercase()) { "€" -> "EUR"; "£" -> "GBP"; "₽" -> "RUB"; "ZŁ" -> "PLN"; else -> token } }
        .distinct().singleOrNull().orEmpty()
    return ReceiptGuess(amount.replace(',','.'), currency)
}

private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
internal fun BookState.encodeBook(): ByteArray {
    val data = JSONArray()
    for (r in rows) data.put(JSONObject().put("id",r.id).put("type",r.kind.name).put("title",r.title)
        .put("receipt",r.receipt).put("day",r.day.toString()).put("amount",r.amount).put("currency",r.currency).put("category",r.category)
        .put("checks",JSONArray(r.checks.map { it.toString() }))
        .put("moves",JSONArray(r.moves.map { JSONObject().put("day",it.date.toString()).put("place",it.place) })))
    return JSONObject().put("version",version).put("rows",data).toString().encodeToByteArray()
}

internal fun decodeBook(bytes: ByteArray): BookState {
    val doc = JSONObject(bytes.decodeToString(throwOnInvalidSequence = true))
    return BookState(doc.getString("version"), doc.getJSONArray("rows").objects().map { obj ->
        val dates = obj.getJSONArray("checks")
        BookRow(obj.getString("id"),BookKind.valueOf(obj.getString("type")),obj.getString("title"),
            LocalDate.parse(obj.getString("day")),obj.getString("category"),obj.getString("currency"),
            obj.getString("amount"),List(dates.length()) { LocalDate.parse(dates.getString(it)) }.toSet(),
            obj.getJSONArray("moves").objects().map { Move(LocalDate.parse(it.getString("day")),it.getString("place")) },obj.optString("receipt",""))
    })
}

/** Only the local Android host owns the book. Never persist raw scans or provider output. */
internal object DailyBook {
    private val lock = Mutex()
    private val revision = MutableStateFlow("")
    val changed = revision.asStateFlow()
    private fun read(file: AtomicFile): BookState {
        val bytes = try { file.readFully() } catch (e: java.io.FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return BookState()
        }
        return decodeBook(bytes)
    }
    suspend fun access(root: File, expected: String? = null, edit: BookEdit? = null,
        verify: () -> Unit): BookState = withContext(Dispatchers.IO) {
        lock.withLock {
            verify()
            val file = AtomicFile(File(root,"halo-daily-v1.json"))
            val current = read(file)
            if (expected != null) check(current.version == expected)
            if (edit == null) { verify(); return@withLock current }
            require(expected != null)
            val after = current.apply(edit,LocalDate.now(),UUID.randomUUID().toString())
            if (after === current) { verify(); return@withLock current }
            val bytes = after.encodeBook()
            require(bytes.size <= 4 * 1024 * 1024)
            verify()
            val out = file.startWrite()
            try { out.write(bytes); verify(); file.finishWrite(out) }
            catch (e: Throwable) { file.failWrite(out); throw e }
            val result = read(file)
            check(result == after)
            revision.value = result.version
            verify()
            result
        }
    }
}
