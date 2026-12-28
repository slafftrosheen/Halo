package com.halo.app.di.tools.host

import android.content.Context
import com.halo.app.cross.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.toolkit.HaloRecordAuthority
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import java.time.LocalDate
import java.time.YearMonth
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

internal class DailyBookTools(private val context: Context, private val foreground: () -> Boolean) : ToolExecutor {
    override fun definitions() = catalogue

    override suspend fun execute(toolCall: ToolCall) = execute(toolCall,ToolExecutionContext())

    override suspend fun execute(toolCall: ToolCall,context: ToolExecutionContext): ToolExecutionResult {
        return executeLocal(toolCall,context)
    }

    private suspend fun executeLocal(toolCall: ToolCall,authorityContext: ToolExecutionContext): ToolExecutionResult {
        val name = toolCall.functionName
        val args = toolCall.arguments
        fun reject(reason: String, kind: ToolRejectionKind = ToolRejectionKind.INVALID_ARGUMENTS) =
            ToolExecutionResult.Rejected(toolCall.id,name,reason,kind)
        if (name != LIST && !(authorityContext.directUserAuthority && authorityContext.exactApproval))
            return reject("Confirm this specific change on the phone.",ToolRejectionKind.PERMISSION_REQUIRED)
        val run = coroutineContext[RunToolScope]
        val local = run?.targetIsLocal ?: (name == LIST && Graph.privacyModes.mode.value == com.halo.app.ai.PrivacyMode.PRIVATE)
        if (!foreground() || !local)
            return reject("Use Planner on the unlocked phone in local mode.",ToolRejectionKind.PERMISSION_REQUIRED)
        return try {
            val authority = HaloRecordAuthority.current(Graph.haloPause)
            fun verify() { check(foreground()); authority.verify(context,Graph.haloPause) }
            verify()
            fun field(key: String) = if (key in args) args.getValue(key) as String else ""
            val query = name == LIST
            val change = if (query) null else {
                val action = actions.getValue(name)
                require(args.keys == fields(action).keys)
                val date = when {
                    "month" in args -> YearMonth.parse(field("month")).atDay(1)
                    "date" in args -> LocalDate.parse(field("date"))
                    else -> LocalDate.now()
                }
                BookEdit(action,date,field("id"),field("title"),field("place"),
                    field("amount"),field("currency"),field("category"))
            }
            if (query) require(args.keys.all { it in setOf("kind","query","month","offset","version","trendCurrency") })
            val kind = if (query) BookKind.valueOf(field("kind")) else null
            val filter = field("query").trim().also { require(it.length <= 96) }
            val month = if ("month" in args) YearMonth.parse(field("month")) else YearMonth.now()
            val trend = field("trendCurrency").uppercase()
            if (trend.isNotEmpty()) {
                require(kind == BookKind.EXPENSE && filter.isEmpty() && java.util.Currency.getInstance(trend).defaultFractionDigits >= 0)
            }
            val offset = if ("offset" in args) (args["offset"] as Number).toDouble().also {
                require(it in 0.0..3000.0 && it % 1 == 0.0)
            }.toInt() else 0
            val expected = field("version").ifEmpty { null }
            require(offset == 0 || expected != null)
            val state = DailyBook.access(context.noBackupFilesDir,expected,change,::verify)
            val output = JSONObject().put("version",state.version).put("today",LocalDate.now().toString())
            if (change != null) {
                val budget = change.action in setOf(BookAction.BUDGET,BookAction.CLEAR_BUDGET)
                val id = if (budget) "$month/${change.currency.uppercase()}" else change.id.ifEmpty { state.version }
                output.put("id",id).put("changed",state.version != expected)
                    .put("present",if (budget) state.limits.any { it.id == id } else state.rows.any { it.id == id })
            } else {
                val found = state.rows.filter { it.kind == kind && (kind != BookKind.EXPENSE || YearMonth.from(it.day) == month) &&
                    it.matches(filter) }
                val rows = JSONArray()
                found.drop(offset).take(6).forEach {
                    val record = JSONObject().put("id",it.id).put("title",it.title).put("date",it.day.toString())
                    when(it.kind) {
                        BookKind.ITEM -> record.put("place",it.moves.last().place)
                            .put("previous",it.moves.dropLast(1).lastOrNull()?.place.orEmpty())
                        BookKind.HABIT -> record.put("streak",it.streak(LocalDate.now())).put("recentDates",JSONArray(it.checks.sortedDescending().take(7).map { day -> day.toString() }))
                        BookKind.EXPENSE -> record.put("amount",it.amount).put("currency",it.currency).put("category",it.category)
                    }
                    rows.put(record)
                }
                output.put("rows",rows).put("count",found.size)
                if (kind == BookKind.EXPENSE) {
                    val totals = JSONObject()
                    found.groupBy { it.currency }.forEach { (currency,items) ->
                        totals.put(currency,items.sumOf { it.amount.toBigDecimal() }.toPlainString())
                    }
                    output.put("totals",totals).put("month",month.toString())
                    if (filter.isEmpty()) {
                        val limits = JSONObject()
                        state.limits.filter { it.month == month }.forEach { limits.put(it.currency,it.amount) }
                        output.put("limits",limits)
                        if (trend.isNotEmpty()) {
                            val amounts = JSONObject()
                            state.trend(month,trend).forEach { (period,total) -> amounts.put(period.toString(),total.toPlainString()) }
                            output.put("trend",amounts).put("trendCurrency",trend)
                        }
                    }
                }
            }
            verify()
            ToolExecutionResult.Success(toolCall.id,name,output.toString())
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { reject("Check adult access and reread the local list before retrying. Verify the date, fields and version.") }
    }

    companion object {
        const val LIST = "halo_daily_list"
        private val actions = mapOf("halo_habit_create" to BookAction.HABIT,"halo_habit_check_in" to BookAction.CHECK,
            "halo_habit_undo" to BookAction.UNCHECK,"halo_item_add" to BookAction.ITEM,
            "halo_item_move" to BookAction.MOVE,"halo_item_undo_move" to BookAction.UNDO_MOVE,
            "halo_expense_record" to BookAction.EXPENSE,"halo_expense_correct" to BookAction.CORRECT,
            "halo_daily_rename" to BookAction.RENAME,"halo_expense_limit" to BookAction.BUDGET,
            "halo_expense_clear_limit" to BookAction.CLEAR_BUDGET)
        val names = actions.keys + LIST
        private val text = mapOf("type" to "string","minLength" to 1,"maxLength" to 96)
        private fun fields(action: BookAction) = (listOf("version","date").filterNot { it == "date" && action in setOf(BookAction.UNDO_MOVE,BookAction.RENAME,BookAction.BUDGET,BookAction.CLEAR_BUDGET) } + when(action) {
            BookAction.HABIT -> listOf("title")
            BookAction.ITEM -> listOf("title","place")
            BookAction.EXPENSE -> listOf("title","amount","category","currency")
            BookAction.MOVE -> listOf("id","place")
            BookAction.CORRECT -> listOf("id","title","amount","category","currency")
            BookAction.RENAME -> listOf("id","title")
            BookAction.BUDGET, BookAction.CLEAR_BUDGET -> listOf("month","amount","currency")
            else -> listOf("id")
        }).associateWith { text }
        private fun tool(id: String,description: String,properties: Map<String,Any>,required: List<String> = properties.keys.toList()) =
            ToolDefinition(id,id,description,mapOf("type" to "object","properties" to properties,
                "required" to required,"additionalProperties" to false))
        internal val catalogue = listOf(tool(LIST,
            "Read local Planner habits, belongings with locations (ITEM with query Parcel for delivery logs), or Sheets expenses and currency totals. Omit query for monthly limits. For six monthly totals ending in month, include trendCurrency as one ISO code without a query. Habit streak includes consecutive days through today or yesterday. Six rows per page. Use YYYY-MM for expenses, default this month. Pass version for subsequent offsets.",
            mapOf("kind" to mapOf("type" to "string","enum" to BookKind.entries.map { it.name }),
                "version" to text,"month" to text,"query" to text,"trendCurrency" to text,"offset" to mapOf("type" to "integer","minimum" to 0,"maximum" to 3000)),listOf("kind"))) +
            actions.map { (id,action) ->
                val summary = when(action) {
                    BookAction.HABIT -> "Add a daily habit."
                    BookAction.ITEM -> "Record a belonging and its current storage place. For a manually logged parcel use title prefix 'Parcel · ' plus a nickname and place for the supplied status. Never infer status or use tracking numbers."
                    BookAction.CHECK -> "Check in once for the chosen habit and date."
                    BookAction.UNCHECK -> "Undo the chosen day's habit check-in."
                    BookAction.MOVE -> "Save a new location for this belonging or user-reported status for a parcel. No carrier lookup."
                    BookAction.UNDO_MOVE -> "Revert the latest location change."
                    BookAction.CORRECT -> "Correct one expense. Keep its exact ID, receipt and any unchanged fields from the list."
                    BookAction.RENAME -> "Rename one habit or belonging. Keep its history."
                    BookAction.CLEAR_BUDGET -> "Remove the exact existing ISO currency limit for YYYY-MM with the amount from the current unfiltered list. Leaves expenses intact."
                    BookAction.BUDGET -> "Set or replace the monthly spending limit for one ISO currency. Read all limits first. Use month YYYY-MM. No future months."
                    BookAction.EXPENSE -> "Add one reviewed expense to the local monthly ledger with decimal amount and ISO currency code."
                    else -> error("Unsupported action")
                }
                tool(id,"$summary Read halo_daily_list first for version and exact ID. Use today from the list for relative dates, YYYY-MM-DD, no future dates. Adult local phone only.",fields(action))
            }

        fun descriptor(definition: ToolDefinition): ToolDescriptor? {
            if (definition.name !in names) return null
            val read = definition.name == LIST
            val create = actions[definition.name] in listOf(BookAction.HABIT,BookAction.ITEM,BookAction.EXPENSE)
            val shape = if (read) mapOf("version" to "string","today" to "string","count" to "integer","rows" to "array","totals" to "object","month" to "string","limits" to "object","trend" to "object","trendCurrency" to "string")
                else mapOf("version" to "string","today" to "string","id" to "string","changed" to "boolean","present" to "boolean")
            return ToolDescriptor(id = ToolId(definition.name),definition = definition,category = ToolCategory.HOST_CONTROL,
                keywords = setOf("parcel","delivery log","habit","check in","belonging","location","expense","receipt","budget","limit","rename","correct","planner","привычка","расход","izdevumi","wydatek"),
                security = if (read) ToolSecurityPolicy.READ_ONLY else ToolSecurityPolicy(ToolRiskClass.REVERSIBLE,
                    ConfirmationPolicy.ALWAYS,ReplaySafety.NEVER_REPLAY),
                execution = ToolExecutionPolicy(maxOutputChars = 16000),
                presentation = ToolPresentation(title = definition.name.removePrefix("halo_").replace('_',' '),
                    actionVerb = if (read) "Read" else "Update",sensitiveArguments = setOf("title","place","category","amount","query").intersect(
                        if (read) setOf("query") else fields(actions.getValue(definition.name)).keys)),
                operability = ToolOperability(capabilityId = CapabilityId("halo.daily.book"),owner = "DailyBook",
                    operation = if (read) ToolOperation.QUERY else if (create) ToolOperation.CREATE else ToolOperation.EDIT,
                    resultEncoding = ToolResultEncoding.JSON,
                    resultSchema = mapOf("type" to "object","properties" to shape.mapValues { mapOf("type" to it.value) },
                        "required" to if (read) listOf("version","today","count","rows") else shape.keys.toList(),"additionalProperties" to false),
                    sourceVersionArguments = if (read) emptySet() else setOf("version"),
                    resultIdFields = if (read) emptySet() else setOf("id","version"),
                    limitations = setOf("Local unlocked adult phone only. Stored records require confirmation. No bank or calendar writes.")))
        }
    }
}
