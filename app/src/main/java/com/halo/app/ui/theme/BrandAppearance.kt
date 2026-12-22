package com.halo.app.ui.theme

import androidx.compose.ui.graphics.Color

// Original pairs retain BrandAssets/theme/halo_themes.json values; Interface 4 adds curated pairs.
internal data class BrandSurfaces(val background: Color, val surface: Color, val raised: Color, val text: Color, val muted: Color)
internal data class BrandAccent(val fill: Color, val ink: Color, val onFill: Color)

internal fun brandSurfaces(dark: Boolean, tone: HaloTone): BrandSurfaces = when {
    true == dark && tone == HaloTone.NATURAL -> BrandSurfaces(Color(0xFF060330), Color(0xFF110E45), Color(0xFF1A1760), Color(0xFFFAFAF4), Color(0xFFB7B9D3))
    true == dark && tone == HaloTone.WARM -> BrandSurfaces(Color(0xFF160E1C), Color(0xFF22182A), Color(0xFF2E2238), Color(0xFFFBF6F0), Color(0xFFC9BCC4))
    true == dark && tone == HaloTone.COOL -> BrandSurfaces(Color(0xFF06142A), Color(0xFF0E2038), Color(0xFF172C48), Color(0xFFF4F8FC), Color(0xFFB3C2D4))
    false == dark && tone == HaloTone.NATURAL -> BrandSurfaces(Color(0xFFFAFAF4), Color(0xFFFFFFFF), Color(0xFFEFF0E8), Color(0xFF060330), Color(0xFF4A4F63))
    false == dark && tone == HaloTone.WARM -> BrandSurfaces(Color(0xFFFFF5EC), Color(0xFFFFFFFF), Color(0xFFF7E9DD), Color(0xFF1A0F14), Color(0xFF5E4F55))
    false == dark && tone == HaloTone.COOL -> BrandSurfaces(Color(0xFFF3F6FA), Color(0xFFFFFFFF), Color(0xFFE5ECF4), Color(0xFF06142A), Color(0xFF46566B))
    dark && tone == HaloTone.PAPER -> BrandSurfaces(Color(0xFF191813), Color(0xFF23221C), Color(0xFF302F27), Color(0xFFF8F5E9), Color(0xFFC4C0AE))
    !dark && tone == HaloTone.PAPER -> BrandSurfaces(Color(0xFFF7F4E9), Color(0xFFFFFDF5), Color(0xFFECE8D9), Color(0xFF26271F), Color(0xFF585C4D))
    dark && tone == HaloTone.SLATE -> BrandSurfaces(Color(0xFF11191C), Color(0xFF1A2529), Color(0xFF29363B), Color(0xFFF0F6F5), Color(0xFFB7C9CB))
    !dark && tone == HaloTone.SLATE -> BrandSurfaces(Color(0xFFEDF2F1), Color(0xFFF9FCFB), Color(0xFFDCE6E5), Color(0xFF172B31), Color(0xFF4C6268))
    else -> error("Unknown brand tone")
}

internal fun brandAccent(dark: Boolean, accent: HaloAccent): BrandAccent = when {
    true == dark && accent == HaloAccent.MINT -> BrandAccent(Color(0xFF0CF2BA), Color(0xFF0CF2BA), Color(0xFF060330))
    false == dark && accent == HaloAccent.MINT -> BrandAccent(Color(0xFF0CF2BA), Color(0xFF047A5E), Color(0xFF060330))
    true == dark && accent == HaloAccent.BLUE -> BrandAccent(Color(0xFF8EC5FF), Color(0xFF8EC5FF), Color(0xFF06142A))
    false == dark && accent == HaloAccent.BLUE -> BrandAccent(Color(0xFF8EC5FF), Color(0xFF1F5FBF), Color(0xFF06142A))
    true == dark && accent == HaloAccent.LILAC -> BrandAccent(Color(0xFFC9B8FF), Color(0xFFC9B8FF), Color(0xFF160E3A))
    false == dark && accent == HaloAccent.LILAC -> BrandAccent(Color(0xFFC9B8FF), Color(0xFF6446D6), Color(0xFF160E3A))
    true == dark && accent == HaloAccent.CORAL -> BrandAccent(Color(0xFFFF9EB3), Color(0xFFFF9EB3), Color(0xFF2A0A14))
    false == dark && accent == HaloAccent.CORAL -> BrandAccent(Color(0xFFFF9EB3), Color(0xFFB8325A), Color(0xFF2A0A14))
    dark && accent == HaloAccent.SAGE -> BrandAccent(Color(0xFFBED5B1), Color(0xFFBED5B1), Color(0xFF182C20))
    !dark && accent == HaloAccent.SAGE -> BrandAccent(Color(0xFFBED5B1), Color(0xFF42643E), Color(0xFF182C20))
    dark && accent == HaloAccent.ROSE -> BrandAccent(Color(0xFFE5BDC9), Color(0xFFE5BDC9), Color(0xFF38202A))
    !dark && accent == HaloAccent.ROSE -> BrandAccent(Color(0xFFE5BDC9), Color(0xFF885066), Color(0xFF38202A))
    accent == HaloAccent.AMBER -> BrandAccent(Color(0xFFFFD27A), Color(if (dark) 0xFFFFD27A else 0xFF885000), Color(0xFF302008))
    accent == HaloAccent.TEAL -> BrandAccent(Color(0xFF60DFD5), Color(if (dark) 0xFF60DFD5 else 0xFF006862), Color(0xFF062D30))
    accent == HaloAccent.IRIS -> BrandAccent(Color(0xFFA3AEFF), Color(if (dark) 0xFFA3AEFF else 0xFF414AAB), Color(0xFF12163A))
    accent == HaloAccent.BERRY -> BrandAccent(Color(0xFFF4A8E5), Color(if (dark) 0xFFF4A8E5 else 0xFF8D327B), Color(0xFF380E31))
    accent == HaloAccent.LIME -> BrandAccent(Color(0xFFC6E977), Color(if (dark) 0xFFC6E977 else 0xFF43600C), Color(0xFF1F2B06))
    accent == HaloAccent.SKY -> BrandAccent(Color(0xFF88DEFF), Color(if (dark) 0xFF88DEFF else 0xFF005F86), Color(0xFF042637))
    else -> error("Unknown brand accent")
}
