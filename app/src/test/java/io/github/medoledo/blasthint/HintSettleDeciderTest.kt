package io.github.medoledo.blasthint

import io.github.medoledo.blasthint.HintSettleDecider.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class HintSettleDeciderTest {

    private val boardA = 0x00FF_0000_0000_00FFL
    private val boardB = 0x0000_00FF_00FF_0000L

    @Test
    fun confirmedStateIsKept() {
        val decider = HintSettleDecider()
        assertEquals(
            Action.KEEP,
            decider.decide(boardA, "sig-a", "sig-a", boardA)
        )
    }

    @Test
    fun trayOnlyChangeDuringDragIsIgnored() {
        val decider = HintSettleDecider()
        // Same board, different tray (piece lifted): never re-plan.
        assertEquals(
            Action.KEEP,
            decider.decide(boardA, "sig-drag", "sig-a", boardA)
        )
        assertEquals(
            Action.KEEP,
            decider.decide(boardA, "sig-drag-2", "sig-a", boardA)
        )
    }

    @Test
    fun realChangeAppliesOnlyAfterRepeating() {
        val decider = HintSettleDecider()
        assertEquals(
            Action.WATCH,
            decider.decide(boardB, "sig-b", "sig-a", boardA)
        )
        assertEquals(
            Action.APPLY,
            decider.decide(boardB, "sig-b", "sig-a", boardA)
        )
    }

    @Test
    fun unstableFrameResetsTheWatch() {
        val decider = HintSettleDecider()
        assertEquals(Action.WATCH, decider.decide(boardB, "sig-b1", "sig-a", boardA))
        assertEquals(Action.WATCH, decider.decide(boardB, "sig-b2", "sig-a", boardA))
        assertEquals(Action.WATCH, decider.decide(boardB, "sig-b1", "sig-a", boardA))
        assertEquals(Action.APPLY, decider.decide(boardB, "sig-b1", "sig-a", boardA))
    }

    @Test
    fun firstPlanStillNeedsTwoReads() {
        val decider = HintSettleDecider()
        assertEquals(Action.WATCH, decider.decide(boardA, "sig-a", null, null))
        assertEquals(Action.APPLY, decider.decide(boardA, "sig-a", null, null))
    }

    @Test
    fun returningToConfirmedClearsPending() {
        val decider = HintSettleDecider()
        assertEquals(Action.WATCH, decider.decide(boardB, "sig-b", "sig-a", boardA))
        assertEquals(Action.KEEP, decider.decide(boardA, "sig-a", "sig-a", boardA))
        // The old pending signature must not apply after a reset.
        assertEquals(Action.WATCH, decider.decide(boardB, "sig-b", "sig-a", boardA))
    }
}
