package top.chanceapi.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import top.chanceapi.widget.ExpansionState.Action

class ExpansionStateTest {
    private val accounts = listOf("a", "b")

    @Test fun batchExpandAndCollapseStayInSync() {
        val closed = ExpansionState(accounts, emptySet())
        assertEquals(Action.EXPAND, closed.action)
        val open = ExpansionState(accounts, closed.apply(closed.action))
        assertEquals(setOf("a", "b"), open.expandedKeys)
        assertEquals(Action.COLLAPSE, open.action)
        val closedAgain = ExpansionState(accounts, open.apply(open.action))
        assertEquals(emptySet<String>(), closedAgain.expandedKeys)
        assertEquals(Action.EXPAND, closedAgain.action)
    }

    @Test fun singleCardTogglesUpdateTheNextBatchAction() {
        val mixed = ExpansionState(accounts, setOf("a"))
        assertEquals(Action.EXPAND, mixed.action)
        val open = ExpansionState(accounts, mixed.toggle("b"))
        assertEquals(Action.COLLAPSE, open.action)
        val mixedAgain = ExpansionState(accounts, open.toggle("a"))
        assertEquals(setOf("b"), mixedAgain.expandedKeys)
        assertEquals(Action.EXPAND, mixedAgain.action)
    }

    @Test fun duplicateBatchEventsDoNotReverseTheFirstEvent() {
        val open = ExpansionState(accounts, setOf("a", "b"))
        val closed = ExpansionState(accounts, emptySet())
        assertEquals(setOf("a", "b"), open.apply(Action.EXPAND))
        assertEquals(emptySet<String>(), closed.apply(Action.COLLAPSE))
    }

    @Test fun newAccountAfterRefreshMakesTheListPartiallyExpanded() {
        val state = ExpansionState(listOf("a", "b", "c"), setOf("a", "b", "removed"))
        assertEquals(setOf("a", "b"), state.expandedKeys)
        assertEquals(Action.EXPAND, state.action)
        assertEquals(setOf("a", "b", "c", "removed"), state.apply(state.action))
        assertEquals(setOf("a", "b", "removed"), state.toggle("removed"))
    }

    @Test fun emptyListDoesNotOfferAnActionOrEraseSavedState() {
        val empty = ExpansionState(emptyList(), setOf("a"))
        assertEquals(Action.NONE, empty.action)
        assertEquals(emptySet<String>(), empty.expandedKeys)
        for (action in Action.entries) assertEquals(setOf("a"), empty.apply(action))
    }
}
