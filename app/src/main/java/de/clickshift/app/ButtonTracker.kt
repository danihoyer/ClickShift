package de.clickshift.app

import de.clickshift.app.ZwiftProtocol.Button

/**
 * Turns the stream of "buttons currently held" frames from the controller
 * into press and release events. The controller repeats identical frames,
 * so only real changes are reported.
 */
class ButtonTracker {
    data class Change(val pressed: List<Button>, val released: List<Button>)

    var held: Set<Button> = emptySet()
        private set

    fun update(now: Set<Button>): Change {
        val change = Change(
            pressed = now.filter { it !in held },
            released = held.filter { it !in now },
        )
        held = now
        return change
    }

    fun reset() { held = emptySet() }
}
