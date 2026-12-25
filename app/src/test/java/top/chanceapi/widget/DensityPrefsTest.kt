package top.chanceapi.widget

import org.junit.Assert.assertEquals
import org.junit.Test

class DensityPrefsTest {
    @Test
    fun keepsKnownDensities() {
        assertEquals(Prefs.DENSITY_STANDARD, Prefs.normalizeDensity(Prefs.DENSITY_STANDARD))
        assertEquals(Prefs.DENSITY_COMPACT, Prefs.normalizeDensity(Prefs.DENSITY_COMPACT))
    }

    @Test
    fun fallsBackToStandardForUnknownValues() {
        assertEquals(Prefs.DENSITY_STANDARD, Prefs.normalizeDensity(null))
        assertEquals(Prefs.DENSITY_STANDARD, Prefs.normalizeDensity(""))
        assertEquals(Prefs.DENSITY_STANDARD, Prefs.normalizeDensity("giant"))
    }
}
