package com.halo.app.cross

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.temporal.ChronoUnit

private fun String.whole(range: IntRange): Int {
    require(all { it in '0'..'9' })
    return toInt().also { require(it in range) }
}

/** Anniversaries always use the original date, including the return of 29 February. */
internal fun milestone(fields: List<String>): ScenarioResult {
    val event = LocalDate.parse(fields[0])
    val asOf = LocalDate.parse(fields[1])
    require(event.year in 1..9990 && asOf.year in 1..9990)
    val days = ChronoUnit.DAYS.between(event,asOf)
    var next = maxOf(0,asOf.year-event.year)
    if (event.plusYears(next.toLong()) < asOf) next++
    val dates = (next..next+7).map { year ->
        val date = event.plusYears(year.toLong())
        listOf(date.toString(),year.toString(),ChronoUnit.DAYS.between(asOf,date).toString())
    }
    return ScenarioResult(listOf(
        (if (days < 0) "Days until" else "Days since") to kotlin.math.abs(days).toString(),
        "Next date" to dates.first()[0],"Days remaining" to dates.first()[2]),
        DataGrid(listOf("Date","Years","Days remaining"),dates),2)
}

internal fun diceOdds(fields: List<String>): ScenarioResult {
    val count = fields[0].whole(1..8)
    val sides = fields[1].whole(2..20)
    val target = fields[2].whole(count..count*sides)
    // At most 20^8 outcomes. Each convolution adds one independent die.
    var ways = longArrayOf(1)
    repeat(count) {
        val next = LongArray(ways.size+sides)
        for (sum in ways.indices) for (face in 1..sides) next[sum+face] += ways[sum]
        ways = next
    }
    val total = ways.sum()
    fun percent(n: Long) = (n.toBigDecimal()*BigDecimal(100)).divide(total.toBigDecimal(),10,
        RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    val rows = (count..count*sides).map { sum ->
        listOf(sum.toString(),ways[sum].toString(),percent(ways[sum]))
    }
    return ScenarioResult(listOf("Exactly" to "$target  ·  ${percent(ways[target])}%",
        "At least" to "$target  ·  ${percent(ways.drop(target).sum())}%",
        "Average" to ((sides+1)*count / 2.0).toString(),"Outcomes" to total.toString()),
        DataGrid(listOf("Sum","Outcomes","Chance %"),rows),2)
}

internal fun rehearsal(fields: List<String>): ScenarioResult {
    val words = fields[0].whole(1..100000)
    val pace = fields[1].whole(40..400)
    fun duration(n: Int): String {
        val seconds = (n*60+pace-1)/pace
        return "${seconds/60}:${(seconds%60).toString().padStart(2,'0')}"
    }
    val parts = minOf(words,10)
    val cues = (1..parts).map {
        val n = words*it/parts
        listOf(duration(n),n.toString(),(words-n).toString())
    }
    return ScenarioResult(listOf("Reading time" to duration(words),"Words" to words.toString(),
        "Words per minute" to pace.toString()),DataGrid(listOf("min:sec","Words read","Words left"),cues),1)
}

// Element order and abridged reference values from https://www.ciaaw.org/abridged-atomic-weights.htm
// The dash means there is no standard atomic weight. Never use mass number as a substitute.
internal data class Element(val z: Int,val symbol: String,val name: String,val weight: String) {
    val period = listOf(2,10,18,36,54,86,118).indexOfFirst { z <= it } + 1
    val column = when {
        z == 1 -> 1
        z == 2 -> 18
        z in 3..4 -> z-2
        z in 5..10 -> z+8
        z in 11..12 -> z-10
        z in 13..18 -> z
        z in 19..36 -> z-18
        z in 37..54 -> z-36
        z in 55..56 -> z-54
        z in 57..71 -> z-54
        z in 72..86 -> z-68
        z in 87..88 -> z-86
        z in 89..103 -> z-86
        else -> z-100
    }
    val row = when (z) { in 57..71 -> 8; in 89..103 -> 9; else -> period }
    val group = when (row) { 8 -> "La–Lu"; 9 -> "Ac–Lr"; else -> column.toString() }
}
internal val elements by lazy {
    """H hydrogen 1.0080
He helium 4.0026
Li lithium 6.94
Be beryllium 9.0122
B boron 10.81
C carbon 12.011
N nitrogen 14.007
O oxygen 15.999
F fluorine 18.998
Ne neon 20.180
Na sodium 22.990
Mg magnesium 24.305
Al aluminium 26.982
Si silicon 28.085
P phosphorus 30.974
S sulfur 32.06
Cl chlorine 35.45
Ar argon 39.95
K potassium 39.098
Ca calcium 40.078
Sc scandium 44.956
Ti titanium 47.867
V vanadium 50.942
Cr chromium 51.996
Mn manganese 54.938
Fe iron 55.845
Co cobalt 58.933
Ni nickel 58.693
Cu copper 63.546
Zn zinc 65.38
Ga gallium 69.723
Ge germanium 72.630
As arsenic 74.922
Se selenium 78.971
Br bromine 79.904
Kr krypton 83.798
Rb rubidium 85.468
Sr strontium 87.62
Y yttrium 88.906
Zr zirconium 91.222
Nb niobium 92.906
Mo molybdenum 95.95
Tc technetium —
Ru ruthenium 101.07
Rh rhodium 102.91
Pd palladium 106.42
Ag silver 107.87
Cd cadmium 112.41
In indium 114.82
Sn tin 118.71
Sb antimony 121.76
Te tellurium 127.60
I iodine 126.90
Xe xenon 131.29
Cs caesium 132.91
Ba barium 137.33
La lanthanum 138.91
Ce cerium 140.12
Pr praseodymium 140.91
Nd neodymium 144.24
Pm promethium —
Sm samarium 150.36
Eu europium 151.96
Gd gadolinium 157.25
Tb terbium 158.93
Dy dysprosium 162.50
Ho holmium 164.93
Er erbium 167.26
Tm thulium 168.93
Yb ytterbium 173.05
Lu lutetium 174.97
Hf hafnium 178.49
Ta tantalum 180.95
W tungsten 183.84
Re rhenium 186.21
Os osmium 190.23
Ir iridium 192.22
Pt platinum 195.08
Au gold 196.97
Hg mercury 200.59
Tl thallium 204.38
Pb lead 207.2
Bi bismuth 208.98
Po polonium —
At astatine —
Rn radon —
Fr francium —
Ra radium —
Ac actinium —
Th thorium 232.04
Pa protactinium 231.04
U uranium 238.03
Np neptunium —
Pu plutonium —
Am americium —
Cm curium —
Bk berkelium —
Cf californium —
Es einsteinium —
Fm fermium —
Md mendelevium —
No nobelium —
Lr lawrencium —
Rf rutherfordium —
Db dubnium —
Sg seaborgium —
Bh bohrium —
Hs hassium —
Mt meitnerium —
Ds darmstadtium —
Rg roentgenium —
Cn copernicium —
Nh nihonium —
Fl flerovium —
Mc moscovium —
Lv livermorium —
Ts tennessine —
Og oganesson —""".lines().mapIndexed { i,line ->
        val (symbol,name,weight) = line.split(' ')
        Element(i+1,symbol,name,weight)
    }
}
internal fun elementReport(raw: String): ScenarioResult {
    val query = when (val input = raw.lowercase()) {
        "aluminum" -> "aluminium"
        "cesium" -> "caesium"
        "sulphur" -> "sulfur"
        else -> input
    }
    val selected = requireNotNull(elements.firstOrNull { query == it.symbol.lowercase() || query == it.name || query == it.z.toString() })
    val rows = elements.filter { it.period == selected.period }.map {
        listOf(it.symbol,it.z.toString(),it.name,it.weight,it.group)
    }
    return ScenarioResult(listOf("Element" to "${selected.symbol}  ·  ${selected.name}",
        "Atomic number" to selected.z.toString(), "Period" to selected.period.toString(),
        "Group or series" to selected.group, "Atomic weight ≈" to selected.weight),
        DataGrid(listOf("Symbol","Atomic number","Element","Atomic weight ≈","Group or series"),rows),1)
}
