package com.barta.keyboard

import com.barta.keyboard.keyboard.DeletePace
import org.junit.Assert.assertEquals
import org.junit.Test

class DeletePaceTest {

    /** Letters deleted in one second of holding; every callback comes [late] ms after its time. */
    private fun inOneSecond(perSecond: Int, late: Long = 0): Int {
        val pace = DeletePace().apply { start(1000) }
        var now = 1000L + late
        var letters = 0
        while (now < 2000) {
            letters += pace.due(now, perSecond)
            now += pace.wait(now) + late
        }
        return letters
    }

    @Test
    fun theSpeedIsKept() {
        for (speed in listOf(5, 20, 35, 70, 100, 150)) {
            assertEquals("$speed", speed.toDouble(), inOneSecond(speed).toDouble(), speed * 0.05 + 1)
            assertEquals("$speed, late", speed.toDouble(), inOneSecond(speed, late = 7).toDouble(), speed * 0.05 + 2)
        }
    }

    @Test
    fun aPauseDeletesNoPile() {
        val pace = DeletePace().apply { start(1000) }
        assertEquals(1, pace.due(1000, 100))
        assertEquals(6, pace.due(3000, 100))
        assertEquals(1, pace.due(3001, 100))
    }

    @Test
    fun stepsFollowTheFinger() {
        fun step(up: Float, was: Int = 0) = DeletePace.step(up, length = 100f, was = was, slack = 16f)
        assertEquals(listOf(0, 0, 1, 1, 2, 2), listOf(-40f, 49f, 50f, 149f, 150f, 900f).map { step(it) })
        assertEquals(2, step(140f, was = 2)) // just below the border: still the faster step
        assertEquals(1, step(130f, was = 2))
        assertEquals(1, step(40f, was = 1))
        assertEquals(0, step(20f, was = 2))
    }
}
