package com.agmmtoo.sartenhto

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.agmmtoo.sartenhto.ai.AiException
import com.agmmtoo.sartenhto.ai.AiProblem
import com.agmmtoo.sartenhto.ai.AiProvider
import com.agmmtoo.sartenhto.ai.SourceLine
import com.agmmtoo.sartenhto.ai.SubtitleTranslator
import com.agmmtoo.sartenhto.ai.TranslationWishes
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Reaches the real services with a made-up key, which costs nothing. Skipped without internet. */
@RunWith(AndroidJUnit4::class)
class AiConnectionTest {
    @Test
    fun everyProviderAnswersAndRejectsAMadeUpKey() = runBlocking {
        for (provider in AiProvider.entries) {
            val translator = SubtitleTranslator(provider, "made-up-key", provider.defaultModel, retryDelaysMs = emptyList())
            try {
                translator.translate(listOf(SourceLine(1, "Hello")), emptyMap(), TranslationWishes("Burmese", "", "")) {}
                fail("${provider.label} accepted a made-up key")
            } catch (e: AiException) {
                assumeTrue("no internet", e.problem != AiProblem.Offline)
                android.util.Log.i("Export", "${provider.label}: ${e.problem}")
                assertTrue("${provider.label}: ${e.problem}", e.problem == AiProblem.BadKey || e.problem == AiProblem.Region)
            }
        }
    }
}
