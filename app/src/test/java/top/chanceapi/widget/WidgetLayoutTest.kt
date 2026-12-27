package top.chanceapi.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {
    @Test
    fun phonePortraitStaysSingleColumn() {
        assertEquals(1, WidgetLayout.columns(320, 3))
        assertEquals(1, WidgetLayout.columns(440, 8))
    }

    @Test
    fun wideWidgetAddsColumns() {
        assertEquals(2, WidgetLayout.columns(460, 3))
        assertEquals(3, WidgetLayout.columns(700, 3))
        assertEquals(3, WidgetLayout.columns(1100, 20))
    }

    @Test
    fun moreThanEightAccountsKeepsAtLeastTwoColumns() {
        assertEquals(2, WidgetLayout.columns(320, 9))
        assertEquals(2, WidgetLayout.columns(0, 12))
    }

    @Test
    fun missingSizeFallsBackToOneColumn() {
        assertEquals(1, WidgetLayout.columns(0, 0))
        assertEquals(1, WidgetLayout.columns(-1, 2))
    }

    @Test
    fun denseRowOnlyForMultipleColumns() {
        assertFalse(WidgetLayout.dense(1))
        assertTrue(WidgetLayout.dense(2))
        assertTrue(WidgetLayout.dense(3))
    }
}
