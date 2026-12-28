package com.halo.app.cross

import android.app.Application
import com.halo.cognition.language.ScenarioKind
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

    @Test fun textPassesAreBoundedAndDoNotFollowLinks() {
        val input = "One   line\nOne line\n\nhello@example.org\nhttps://example.org/a."
        val unique = cleanExcerpt(input,TextPass.UNIQUE)
        assertEquals(1,unique.duplicates)
        assertEquals("One line\nhello@example.org\nhttps://example.org/a.",unique.result)
        assertEquals("https://example.org/a",cleanExcerpt(input,TextPass.LINKS).result)
        val hidden = cleanExcerpt(input,TextPass.MASK)
        assertEquals(listOf(4),hidden.privateLines)
        assertFalse("hello" in hidden.result)
        assertEquals("- [x] old\n- [ ] new",cleanExcerpt("- [x] old\nnew",TextPass.CHECKLIST).result)
        assertFalse(privateLine("a".repeat(16000)))
        assertTrue(runCatching { cleanExcerpt("x".repeat(16385),TextPass.CLEAN) }.isFailure)
    }

    @Test fun decimalSummaryBlankRowsAndSafeSortedCopies() {
        val table = DataGrid.csv("Name,Score\r\n\"Blue, bird\",0.1\r\nBlue,0.2\r\nBlue,\r\n=MAX(A1),-10")
        val filtered = table.view("Blue",1,-1)
        assertEquals(listOf("0.3","0.15","0.1","0.2"),filtered.summary(1))
        assertEquals(listOf("0.2","0.1",""),filtered.rows.map { it[1] })
        assertEquals(4,table.rows.size)
        assertEquals("Blue, bird",table.rows.first()[0])
        val safe = DataGrid.csv(table.safeCsv())
        assertEquals(listOf("'=MAX(A1)","-10"),safe.rows.last())
        val bars = table.bars(1)
        assertTrue(bars.first().first < bars.first().second)
        assertTrue(bars.last().first > bars.last().second)
        assertTrue(runCatching { DataGrid.csv("x,y\n1") }.isFailure)
        assertTrue(DataGrid.csv("T\n1e2000").summary(0).isEmpty())
    }

    @Test fun jsonPointerKeysAndPrecisionSurviveFormatting() {
        val source = """[{"a/b~":9007199254740993,"name":"=1+2"},{"name":"Līga","other":null}]"""
        val parsed = reviewJson(source)
        assertEquals("/0/a~1b~0",parsed.entries.first().path)
        assertEquals("9007199254740993",parsed.entries.first().value)
        assertEquals(parsed.entries,reviewJson(parsed.formatted).entries)
        val table = requireNotNull(parsed.table)
        assertEquals(listOf("a/b~","name","other"),table.header)
        assertEquals("'=1+2",DataGrid.csv(table.safeCsv()).rows.first()[1])
        assertNull(reviewJson("""[{"nested":{"v":1}}]""").table)
        for (invalid in listOf("""{"x":1,"x":2}""","{} []","[".repeat(18)+"]".repeat(18),"[1,]"))
            assertTrue(invalid,runCatching { reviewJson(invalid) }.isFailure)
    }

    @Test fun captionFormatsRoundTripAndRespectTheChosenRange() {
        val lines = listOf(HaloRecordCaption(0,900,"skip"),HaloRecordCaption(1000,2500,"<Hi> & you",'A'),
            HaloRecordCaption(2000,3100,"=1,\"test\""),HaloRecordCaption(3200,4500,"skip"))
        val window = HaloRecordWindow(1000,3200)
        val web = haloRecordTextExport(lines,window,HaloRecordExportFormat.WEBVTT,"Speaker")
        assertTrue(web.startsWith("WEBVTT\n\n00:00:00.000 --> 00:00:01.000"))
        assertTrue("&lt;Hi&gt; &amp;" in web)
        assertEquals(Cue(0,1000,"Speaker A: <Hi> & you"),readCues(web).first())
        val csv = haloRecordTextExport(lines,window,HaloRecordExportFormat.TIMELINE,"Speaker")
        assertEquals(listOf("1000","2100","","'=1,\"test\""),DataGrid.csv(csv).rows.last())
        assertFalse("skip" in csv)
        val srt = haloRecordTextExport(lines,window,HaloRecordExportFormat.SUBTITLES,"Speaker")
        assertEquals(readCues(web),readCues(srt))
        assertEquals(2,cueGrid(readCues(web)).rows.size)
        assertTrue(runCatching { readCues("00:00:02,000 --> 00:00:01,000\nHi") }.isFailure)
        assertEquals("",haloRecordTextExport(emptyList(),window,HaloRecordExportFormat.WEBVTT,"Speaker"))
    }

    @Test fun explicitInputToolsAreRegisteredWithNoImplicitAccess() = runBlocking {
        val host = InlineReviewTools(org.robolectric.RuntimeEnvironment.getApplication()) { true }
        val registry = ToolRegistry(listOf(host),host.definitions().map { requireNotNull(HaloToolDescriptors.assistant(it)) })
        assertTrue(registry.operabilityReport(listOf(ToolFeatureOperability("inline",InlineReviewTools.names))).isEmpty())
        fun inspect(id: String, vararg fields: Pair<String,String>) = InlineReviewTools.inspect(id,mapOf(*fields))
        val pair = inspect(InlineReviewTools.COLOR,"text" to "#ffffff #000000","direction" to "VERTICAL")
        assertEquals(21.0,pair.getDouble("ratio"),.01)
        assertTrue(pair.getString("css").contains("180deg"))
        assertEquals(1.0,contrastRatio(0,0),0.0)
        val result = inspect(InlineReviewTools.TEXT,"text" to "a\na\nb","pass" to "UNIQUE")
        assertEquals("a\nb",result.getString("preview"))
        assertEquals("3",inspect(InlineReviewTools.TABLE,"text" to "n\n2\n1","filter" to "","order" to "DESC","column" to "1").getString("total"))
        assertFalse(inspect(InlineReviewTools.JSON,"text" to """{"name":"private content"}""","filter" to "").toString().contains("private content"))
        assertEquals(1,inspect(InlineReviewTools.CUES,"text" to "1\n00:00:00,000 --> 00:00:01,000\nHi","filter" to "hi").getInt("matches"))
        assertTrue(runCatching { inspect(InlineReviewTools.JSON,"text" to "[]","filter" to "","path" to "x") }.isFailure)
        for (id in listOf(InlineReviewTools.COLOR, InlineReviewTools.JSON, InlineReviewTools.CUES, InlineReviewTools.TABLE, InlineReviewTools.TEXT)) {
            val call = com.halo.sdk.provider.ToolCall("test",id,mapOf("text" to "test"))
            assertTrue(host.execute(call) is ToolExecutionResult.Rejected)
        }
    }

    @Test fun splitAmountsAlwaysConserveMinorUnits() {
        for ((currency,amount) in listOf("USD" to "70.01","JPY" to "91","KWD" to "1.012")) {
            for (people in listOf(1,2,3,7,99)) {
                val result = scenarioResult(ScenarioKind.SPLIT,listOf(amount,currency,people.toString(),"7.5"))
                val shares = result.table.rows.map { it[1].toBigDecimal() }
                val expected = result.values[0].second.substringBefore(" ").toBigDecimal()
                assertEquals(expected,shares.reduce { a,b -> a+b })
                assertTrue(shares.first()-shares.last() <= expected.ulp())
                assertEquals(people,result.table.rows.size)
                assertEquals(result.table,DataGrid.csv(result.table.safeCsv()))
            }
        }
        val example = scenarioResult(ScenarioKind.SPLIT,listOf("21.50","EUR","3","10"))
        assertEquals(listOf("7.89","7.88","7.88"),example.table.rows.map { it[1] })
        for (fields in listOf(listOf("1.11","JPY","3","0"),listOf("100","EUR","0","0"),
            listOf("-21","EUR","1","0"),listOf("1","EUR","2","200")))
            assertTrue(runCatching { scenarioResult(ScenarioKind.SPLIT,fields) }.isFailure)
    }

    @Test fun roundedPaymentsAlwaysSettleAndExtraChangesComparison() {
        fun plan(rate: String,extra: String) = scenarioResult(ScenarioKind.LOAN,listOf("10000","EUR",rate,"36",extra))
        val fixed = plan("5","0")
        assertEquals("299.71",fixed.table.rows.first()[1])
        val early = plan("5","70")
        assertTrue(early.table.rows.size < fixed.table.rows.size)
        assertTrue(early.values.toMap().getValue("Interest saved").substringBefore(" ").toBigDecimal().signum() > 0)
        for (item in listOf(fixed, early,plan("0","0"),plan("0","20000"))) {
            assertEquals("0.00",item.table.rows.last()[4])
            assertEquals("10000.00".toBigDecimal(),item.table.rows.sumOf { it[2].toBigDecimal() })
            assertEquals(item.values.toMap()["Total paid"],item.table.rows.sumOf { it[1].toBigDecimal() }.toPlainString()+" EUR")
        }
        assertEquals("0.00 EUR",plan("0","0").values.toMap()["Total interest"])
        assertTrue(runCatching { scenarioResult(ScenarioKind.LOAN,listOf("1000","EUR","1","601","0")) }.isFailure)
    }

    @Test fun dateBoundsLeapDaysAndWeekendsAreExplicit() {
        val span = scenarioResult(ScenarioKind.DATES,listOf("2024-02-28","2024-03-04","false"))
        assertEquals(listOf("5","3","2"),span.values.map { it.second })
        assertEquals(2,span.table.rows.size)
        val same = listOf("2024-03-03","2024-03-03")
        assertEquals(0,scenarioResult(ScenarioKind.DATES,same+"false").table.rows.size)
        assertEquals("1",scenarioResult(ScenarioKind.DATES,same+"true").values.last().second)
        assertTrue(runCatching { scenarioResult(ScenarioKind.DATES,listOf("2024-01-02","2024-01-01","false")) }.isFailure)
        assertTrue(runCatching { scenarioResult(ScenarioKind.DATES,listOf("2000-01-01","2024-01-01","true")) }.isFailure)
    }

    @Test fun calculationFencesAndRegisteredOperationsShareArguments() {
        for ((kind,seed) in listOf(ScenarioKind.SPLIT to "70.01|USD|7|8",
            ScenarioKind.DISPLAY to "FFE2B8",ScenarioKind.ELEMENT to "Fe",ScenarioKind.PACE to "600|120",ScenarioKind.DICE to "2|6|7",
            ScenarioKind.MILESTONE to "2024-02-29|2027-01-01",
            ScenarioKind.LOAN to "10000|EUR|5|36|20",ScenarioKind.DATES to "2026-03-01|2026-04-02|true")) {
            val args = requireNotNull(scenarioSeed(kind,seed))
            val response = InlineReviewTools.inspect(kind.tool,kind.arguments(args))
            assertEquals(scenarioResult(kind,args).summary(kind),response.getString("summary"))
            assertEquals(seed,response.getString("seed"))
            assertNull(scenarioSeed(kind,seed+"\nmore"))
            assertNull(scenarioSeed(kind,seed+"|extra"))
            assertTrue(runCatching { InlineReviewTools.inspect(kind.tool,kind.arguments(args)+("action" to "save")) }.isFailure)
        }
    }

    @Test fun allElementsAreSearchableAndTableCoordinatesAreUnique() {
        assertEquals(118,elements.size)
        assertEquals(118,elements.map { it.row to it.column }.distinct().size)
        for (element in elements) {
            val value = elementReport(element.name)
            assertEquals(value.values,elementReport(element.symbol).values)
            assertEquals(value.values,elementReport(element.z.toString()).values)
            assertTrue(value.table.rows.any { it[0] == element.symbol })
        }
        assertEquals("55.845",elementReport("iron").values.last().second)
        assertEquals("—",elementReport("Og").values.last().second)
        assertNull(scenarioSeed(ScenarioKind.ELEMENT,"0"))
    }

    @Test fun oddsUseOutcomeCountsAndLimitBothDimensions() {
        val result = diceOdds(listOf("2","6","7"))
        assertEquals("6",result.table.rows[5][1])
        assertEquals(36L,result.table.rows.sumOf { it[1].toLong() })
        assertEquals(25600000000L,diceOdds(listOf("8","20","80")).table.rows.sumOf { it[1].toLong() })
        for (bad in listOf("0|6|1","9|2|10","2|21|42","3|4|13","2|6|1","2|6|7.5")) {
            assertNull(scenarioSeed(ScenarioKind.DICE,bad))
        }
    }

    @Test fun milestoneReturnsToLeapDayAndSupportsFutureEvents() {
        val days = milestone(listOf("2024-02-29","2027-02-28"))
        assertEquals(listOf("2027-02-28","3","0"),days.table.rows.first())
        assertEquals("2028-02-29",days.table.rows[1][0])
        assertEquals("31",milestone(listOf("2027-02-01","2027-01-01")).values.first().second)
        assertNull(scenarioSeed(ScenarioKind.MILESTONE,"2023-02-29|2024-01-01"))
    }

    @Test fun cueBoundariesAndDurationsRespectText() {
        val plan = rehearsal(listOf("600","120"))
        assertEquals("5:00",plan.values.first().second)
        assertEquals(listOf("5:00","600","0"),plan.table.rows.last())
        assertEquals("0:01",rehearsal(listOf("1","100")).values.first().second)
        assertNull(scenarioSeed(ScenarioKind.PACE,"600|0"))
        val text = "Hello world\n晚安\n" + "a".repeat(47) + "📚" + "b".repeat(47)
        val cues = scriptCues(text)
        assertEquals(2,cues[1].units)
        assertEquals(text.replace("\n",""),cues.joinToString("") { it.text })
        assertTrue(cues.none { it.text.last().isHighSurrogate() })
    }

    @Test fun parcelLogUsesTheVersionedItemHistoryAndUndo() {
        val today = java.time.LocalDate.of(2026,12,24)
        val saved = BookState().apply(BookEdit(BookAction.ITEM,today,title = PARCEL_PREFIX+"Books",place = "Ordered"),today,"v1")
        val item = saved.rows.single()
        assertTrue(item.isParcel)
        val updated = saved.apply(BookEdit(BookAction.MOVE,today,item.id,place = "In transit"),today,"v2")
        val restored = decodeBook(updated.encodeBook())
        assertEquals("In transit",restored.rows.single().moves.last().place)
        assertTrue(restored.rows.single().matches("books"))
        val undo = restored.apply(BookEdit(BookAction.UNDO_MOVE,today,item.id),today,"v3")
        assertEquals(item,undo.rows.single())
    }
    @Test fun noteFrequencyRequiresSingleValidKey() {
        val value = InlineReviewTools.inspect(InlineReviewTools.PITCH,mapOf("text" to "A4"))
        assertEquals(440.0,value.getDouble("hz"),0.000001)
        assertEquals(220.0,keyPitch("A3"),0.000001)
        assertEquals(277.18,keyPitch("C#4"),0.01)
        for (invalid in listOf("A0","E#4","C5 D5","C#","x3")) assertTrue(runCatching { keyPitch(invalid) }.isFailure)
    }
}
