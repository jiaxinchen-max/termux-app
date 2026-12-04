package com.android.aaptcompiler.android

import com.android.aaptcompiler.parse
import com.android.aaptcompiler.android.LocaleData.localeDataComputeScript
import org.junit.Assert.*
import org.junit.Test

/** Original AAPT only. Built/tested on 6022; no host SDK or replacement qualifier parser. */
class ResourceConfigurationTest {
    @Test fun implicitScriptsMatchTheRequestedScriptWithRegionalFallback() {
        val target = parse("b+zh+Hant+HK")
        assertTrue(parse("zh-rTW").match(target))
        assertFalse(parse("zh-rCN").match(target))
    }
    @Test fun explicitScriptMismatchCannotMatchItselfInsteadOfTheRequest() {
        val target = parse("b+zh+Hant+TW")
        assertFalse(parse("b+zh+Hans+CN").match(target))
        assertTrue(parse("b+zh+Hant+TW").match(target))
    }
    @Test fun resourceTableNaturalOrderPreservesArabicBeforeLowerPriorityOrientation() {
        val target = parse("ar-rEG-port-xhdpi-v35")
        localeDataComputeScript(target.localeScript, target.language, target.country)
        target.localeScriptWasComputed = true
        val configs = listOf(parse("ar-rEG"), parse("port"), parse("")).sorted()
        var best = configs.first()
        for (candidate in configs) if (candidate.match(target) && candidate.isBetterThan(best, target)) best = candidate
        assertEquals("ar", best.unpackLanguage())
    }
    @Test fun englishDefaultPreferenceAndSameScriptMatchingFollowOriginalAapt() {
        val target = parse("b+en+Latn+US")
        val fallback = parse("")
        val british = parse("en-rGB")
        assertTrue(british.match(target))
        assertTrue(parse("en-rUS").match(target))
        assertTrue(fallback.isLocaleBetterThan(british, target))
        assertFalse(british.isLocaleBetterThan(fallback, target))
    }
}
