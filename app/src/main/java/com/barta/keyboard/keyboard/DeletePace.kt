package com.barta.keyboard.keyboard

/**
 * How many letters a held ⌫ deletes and when: so many per second, also when the phone is busy for a
 * moment or when more than one letter falls into a frame. Plain numbers, so it can be tested.
 */
class DeletePace {
    /** When the next letter goes, in ms of the caller's clock. */
    private var next = 0.0

    /** The first letter goes at [at]. */
    fun start(at: Long) {
        next = at.toDouble()
    }

    /** The letters to delete [now], at least one, at [perSecond]. */
    fun due(now: Long, perSecond: Int): Int {
        val gap = 1000.0 / perSecond
        val count = (1 + ((now - next) / gap).toInt()).coerceIn(1, MAX_AT_ONCE)
        next += count * gap
        // The phone hung: go on from here instead of deleting a pile of letters at once.
        if (next < now) next = now.toDouble()
        return count
    }

    /** How long to wait after [due]: until the next letter, but not less than a frame. */
    fun wait(now: Long): Long = (next - now).toLong().coerceAtLeast(FRAME_MS)

    companion object {
        private const val MAX_AT_ONCE = 6
        private const val FRAME_MS = 16L

        /**
         * The speed step (0, 1 or 2) for a finger that is [up] px above where it pressed ⌫. [length]:
         * a step in px, one row of keys by default. From the middle of ⌫ the next row begins half a
         * row up, so step 1 starts at half a [length] and step 2 one [length] further. On the way
         * down a step ends [slack] px later, so it does not flicker at the border.
         */
        fun step(up: Float, length: Float, was: Int, slack: Float): Int {
            fun at(v: Float) = if (v >= length * 1.5f) 2 else if (v >= length * 0.5f) 1 else 0
            val step = at(up)
            return if (step < was) minOf(was, at(up + slack)) else step
        }
    }
}
