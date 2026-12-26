package com.halo.app.cross

import android.app.Application
import com.halo.app.data.workspace.PreviewFormats
import com.halo.app.di.tools.HaloToolDescriptors
import com.halo.app.di.tools.host.DailyBookTools
import com.halo.app.di.tools.host.InlineReviewTools
import com.halo.app.ui.cards.PlotProgram
import com.halo.app.ui.cards.plotPresets
import com.halo.app.ui.toolkit.*
import com.halo.app.wasm.*
import com.halo.runtime.cognition.tools.*
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [33])
class CrossAppTest {
    @get:Rule val folder = TemporaryFolder()
    private val today = LocalDate.of(2026,3,29)

    @Test fun datesCheckInAndMoveHistory() {
        val habit = BookState().apply(BookEdit(BookAction.HABIT,today,title = "Read"),today,"one")
        val check = BookEdit(BookAction.CHECK,today,"one")
        val done = habit.apply(check,today,"two")
        assertSame(done,done.apply(check,today,"three"))
        assertTrue(runCatching { done.apply(check.copy(day = today.plusDays(1)),today,"x") }.isFailure)
        assertTrue(runCatching { done.apply(check.copy(day = today.minusDays(1)),today,"x") }.isFailure)
        val undone = done.apply(check.copy(action = BookAction.UNCHECK),today,"three")
        assertEquals(habit.rows,undone.rows)
        val item = done.apply(BookEdit(BookAction.ITEM,today,title = "Keys",place = "Door"),today,"keys")
        val moved = item.apply(BookEdit(BookAction.MOVE,today,"keys",place = "Desk"),today,"next")
        assertEquals(listOf("Door","Desk"), moved.rows.first().moves.map { it.place })
        assertEquals(moved,decodeBook(moved.encodeBook()))
        assertEquals(item.rows,moved.apply(BookEdit(BookAction.UNDO_MOVE,today,"keys"),today,"undo").rows)
    }

    @Test fun reviewedReceiptsAndExactTotals() {
        val scan = "Kafija 1,00 EUR\nKopā 2,50 €"
        assertEquals(ReceiptGuess("2.50","EUR"),receiptGuess(scan))
        assertEquals("",receiptGuess("1.45 USD\n1.40 EUR").currency)
        val row = BookEdit(BookAction.EXPENSE,today,title = "=A1",amount = "2,50",currency = "eur",
            category = "+coffee",receipt = receiptKey(scan))
        val first = BookState().apply(row,today,"1")
        assertFalse(first.encodeBook().decodeToString().contains("Kafija"))
        assertTrue(runCatching { first.apply(row,today,"x") }.isFailure)
        assertTrue(runCatching { first.apply(row.copy(receipt = "",amount = "1.005"),today,"x") }.isFailure)
        val repeat = first.apply(row.copy(allowDuplicate = true),today,"2")
        val all = repeat.apply(row.copy(currency = "USD",receipt = ""),today,"3")
        val totals = all.breakdown(YearMonth.from(today))
        assertEquals("5.00",totals["EUR"]?.get("+coffee")?.toPlainString())
        assertEquals("2.50",totals["USD"]?.get("+coffee")?.toPlainString())
        assertTrue(all.breakdown(YearMonth.from(today).minusMonths(1)).isEmpty())
        assertTrue(runCatching { ledgerCsv(all.rows) }.isFailure)
        assertTrue(ledgerCsv(first.rows).contains("'=A1"))
        assertEquals(all,decodeBook(all.encodeBook()))
    }

    @Test fun correctionsPreserveReceiptAndMonthlyLimits() {
        val march = YearMonth.from(today)
        val add = BookEdit(BookAction.EXPENSE,today,title = "Bus",amount = "2.50",currency = "EUR",
            category = "Travel",receipt = receiptKey("ride"))
        val budget = BookEdit(BookAction.BUDGET,today,currency = "EUR",amount = "120")
        val first = BookState().apply(add,today,"ride").apply(budget,today,"v2")
        val corrected = first.apply(add.copy(action = BookAction.CORRECT,id = "ride",amount = "5,55",receipt = ""),today,"v3")
        assertEquals(first.rows.single().receipt,corrected.rows.single().receipt)
        assertEquals("ride",corrected.rows.single().id)
        assertEquals("5.55",corrected.trend(march,"EUR").last().second.toPlainString())
        assertEquals("120.00",corrected.limits.single().amount)
        assertEquals(corrected,decodeBook(corrected.encodeBook()))
        assertSame(corrected,corrected.apply(budget,today,"ignored"))
        val other = corrected.apply(add.copy(currency = "USD",receipt = ""),today,"usd")
        assertEquals("5.55",other.trend(march,"EUR").last().second.toPlainString())
        assertEquals("2.50",other.trend(march,"USD").last().second.toPlainString())
        assertEquals(march.minusMonths(5),other.trend(march,"USD").first().first)
        val remove = budget.copy(action = BookAction.CLEAR_BUDGET)
        assertTrue(runCatching { other.apply(remove.copy(amount = "80"),today,"wrong") }.isFailure)
        val cleared = other.apply(remove,today,"cleared")
        assertTrue(cleared.limits.isEmpty())
        assertEquals(other.rows,cleared.rows)
        assertTrue(runCatching { moneyValue("1.20","JPY") }.isFailure)
        assertTrue(runCatching { other.apply(budget.copy(amount = "-12"),today,"bad") }.isFailure)
        val oldJson = """{"version":"legacy","rows":[]}""".encodeToByteArray()
        assertTrue(decodeBook(oldJson).limits.isEmpty())
    }

    @Test fun habitRenameKeepsCheckInsAndLocationHistory() {
        val first = BookEdit(BookAction.HABIT,today.minusDays(7),title = "Read")
        val record = BookState().apply(first,today,"id")
            .apply(BookEdit(BookAction.CHECK,today.minusDays(2),"id"),today,"v2")
            .apply(BookEdit(BookAction.CHECK,today.minusDays(1),"id"),today,"v3")
            .apply(BookEdit(BookAction.RENAME,today,"id","Study"),today,"v4")
        assertTrue(record.rows.single().matches("STUD"))
        assertEquals(2,record.rows.single().streak(today))
        assertEquals(0,record.rows.single().streak(today.plusDays(1)))
        assertTrue(runCatching { record.apply(first.copy(title = "STUDY"),today,"id2") }.isFailure)
        val bag = record.apply(BookEdit(BookAction.ITEM,today,title = "Bag",place = "Door"),today,"bag")
            .apply(BookEdit(BookAction.MOVE,today,"bag",place = "Office"),today,"v5")
            .apply(BookEdit(BookAction.RENAME,today,"bag","Backpack"),today,"v6")
        assertTrue(bag.rows.first().matches("office"))
        assertEquals(2,bag.rows.first().moves.size)
    }

    @Test fun dailyRegistryRequiresExplicitApprovalForEveryMutation() = runBlocking {
        val host = DailyBookTools(org.robolectric.RuntimeEnvironment.getApplication()) { true }
        val definitions = host.definitions()
        val registry = ToolRegistry(listOf(host),definitions.map { requireNotNull(HaloToolDescriptors.assistant(it)) })
        assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("daily",DailyBookTools.names))).isEmpty())
        for (name in DailyBookTools.names - DailyBookTools.LIST) {
            val descriptor = requireNotNull(registry.descriptor(name))
            assertEquals(setOf("version"),descriptor.operability?.sourceVersionArguments)
            assertEquals(ReplaySafety.NEVER_REPLAY,descriptor.security.replaySafety)
            val call = com.halo.sdk.provider.ToolCall("test",name,emptyMap())
            assertTrue(host.execute(call) is ToolExecutionResult.Rejected)
        }
    }

    @Test fun staleEditsAndRevocation() = runBlocking {
        val root = folder.newFolder()
        val add = BookEdit(BookAction.HABIT,today,title = "Read")
        val attempts = (1..2).map { n ->
            async { runCatching { DailyBook.access(root,"empty",add.copy(title = "Read $n")) {} } }
        }.awaitAll()
        assertEquals(1,attempts.count { it.isSuccess })
        val saved = DailyBook.access(root) {}
        var verified = 0
        assertTrue(runCatching {
            DailyBook.access(root,saved.version,add) { check(++verified < 3) }
        }.isFailure)
        assertEquals(saved,DailyBook.access(root) {})
    }

    @Test fun fileSearchDiffAndBoundaries() = runBlocking {
        val store = ProjectStore(folder.newFolder())
        val project = store.create("Local",{ true }) {
            File(it,"notes.md").writeText("one\r\nTwo\n")
            File(it,"data.bin").writeText("two")
            File(it,"main.rs").writeText("two\n")
        }
        val files = store.files(project)
        val matches = store.findIn(project,files,"two",false) { true }
        assertEquals(2,matches.hits.size)
        assertEquals(5,matches.hits.single { it.path == "notes.md" }.start)
        assertEquals(1,store.findIn(project,files,"two",true) { true }.hits.size)
        assertTrue(runCatching { store.findIn(project,files,"two",true) { false } }.isFailure)
        assertTrue(PreviewFormats.text("src/main.rs"))
        assertFalse(PreviewFormats.text("main.rs.bin"))
        assertEquals(listOf(LineChange(2,null,"b"),LineChange(null,2,"c")),changedLines("a\nb\n","a\nc\n"))
        assertEquals(listOf(LineChange(null,2,"")),changedLines("a","a\n"))
        assertTrue(changedLines("abc","abc").isEmpty())
        assertEquals(2000,changedLines("a\n".repeat(1000),"b\n".repeat(1000)).size)
    }

    @Test fun copiedNamesAndSensitiveLines() {
        for (name in listOf("../a","x:y","a\\b","..","f\u202Ex","a\nb"))
            assertTrue(runCatching { copyName(name) }.isFailure)
        assertEquals("Rīga.pdf",copyName(" Rīga.pdf "))
        assertTrue(privateLine("person@example.org"))
        assertTrue(privateLine("tel +44 123 4567"))
        assertFalse(privateLine("Subtotal 20"))
        val result = InlineReviewTools.inspect(InlineReviewTools.REVIEW,mapOf("text" to "Total 12.35 EUR\nperson@example.org"))
        assertEquals(2,result.getJSONArray("possiblePrivateLines").getInt(0))
        assertEquals("12.35",result.getString("amount"))
        assertFalse(result.toString().contains("person"))
    }

    @Test fun transcriptPreservesTimeAndSpeaker() {
        val row = HaloRecordCaption(1000,2500,"one",'A')
        val changed = correctCaption(listOf(row),0,row,"  two\nwords  ")
        assertEquals(row.copy(text = "two words"),changed.single())
        assertTrue(runCatching { correctCaption(changed,0,row,"stale") }.isFailure)
        val payload = haloRecordTextExport(changed,HaloRecordWindow(1000,3000),HaloRecordExportFormat.SUBTITLES,"Speaker")
        assertTrue(payload.contains("two words"))
        assertTrue(haloRecordCaptionLines(changed,HaloRecordWindow(1500,3000)).isEmpty())
        assertNull(sensorAge(6_000_000_000,0))
        assertNull(sensorAge(1,2))
        assertNull(recordingPeakDb(0))
        assertEquals(0f,requireNotNull(recordingPeakDb(32768)),0.01f)
        assertEquals(-6.02f,requireNotNull(recordingPeakDb(16384)),0.01f)
        assertEquals(2L,sensorAge(2_900_000_000,0))
    }

    @Test fun allPresetsAndOperationsHaveContracts() {
        for ((name,source) in plotPresets) {
            val p = PlotProgram.compile(source)
            assertNotNull(name,p.sample(p.spec.x.initial,p.spec.a.initial,p.spec.b.initial))
        }
        val features = listOf(ToolFeatureOperability("review",InlineReviewTools.names),ToolFeatureOperability("book",DailyBookTools.names),
            ToolFeatureOperability("project",ProjectInspectTools.names))
        val descriptors = (InlineReviewTools.catalogue + DailyBookTools.catalogue + ProjectInspectTools.catalogue).map {
            requireNotNull(HaloToolDescriptors.assistant(it))
        }
        assertEquals(emptyList<ToolOperabilityProblem>(),ToolOperabilityReview.inspect(features,descriptors))
    }
}
