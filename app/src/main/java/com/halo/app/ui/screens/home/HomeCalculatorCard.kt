package com.halo.app.ui.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.ui.cards.*
import com.halo.runtime.cognition.native.NativeCalculationCard

/** History is display only. The latest native reply separately owns the exact-decimal Calculate next action. */
@Composable
internal fun HomeCalculatorCard(turnId: String, calculation: NativeCalculationCard) {
    val source = stringResource(R.string.home_tool_calculator)
    val body = HaloCardBody.Summary(calculation.displayValue)
    HaloCardDeck(listOf(HaloCardData("$turnId:calc", HaloCardType.FACT, calculation.expression, body,
        HaloCardSource(source), calculation.displayValue)))
}
