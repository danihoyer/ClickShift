package de.clickshift.app

import de.clickshift.app.ZwiftProtocol.Button

/**
 * Turns controller button states into gear changes.
 * Right Click v2 puck: Plus = shift up (+1), B = shift down (-1).
 * Left puck (if ever used): Minus = shift down.
 */
class ShiftMapper {
    companion object {
        val UP = setOf(Button.SHIFT_UP_RIGHT)
        val DOWN = setOf(Button.B, Button.SHIFT_UP_LEFT)
    }

    private var last: Set<Button> = emptySet()

    fun direction(button: Button): Int = when (button) {
        in UP -> 1
        in DOWN -> -1
        else -> 0
    }

    /** Returns the buttons that went from released to pressed with this update. */
    fun newlyPressed(pressed: Set<Button>): List<Button> {
        val result = pressed.filter { it !in last }
        last = pressed
        return result
    }

    /** Direction of a shift button that is still held down, or 0. */
    fun heldDirection(): Int = last.map { direction(it) }.firstOrNull { it != 0 } ?: 0

    fun reset() { last = emptySet() }
}
