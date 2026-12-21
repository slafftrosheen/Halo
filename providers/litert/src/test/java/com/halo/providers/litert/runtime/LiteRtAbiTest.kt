package com.halo.providers.litert.runtime

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LiteRtAbiTest {
    @Test fun acceptsOnlyProcessesWithAPackagedNativeEngine() {
        for (abi in listOf("arm64-v8a", "x86_64")) {
            assertNull(LiteRtEngineConfigFactory.abiBlocker(listOf(abi), true))
            assertNotNull(LiteRtEngineConfigFactory.abiBlocker(listOf(abi), false))
        }
        assertNotNull(LiteRtEngineConfigFactory.abiBlocker(listOf("armeabi-v7a", "x86"), true))
    }
}
