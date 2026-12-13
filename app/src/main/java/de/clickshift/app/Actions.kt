package de.clickshift.app

import android.content.Context
import de.clickshift.app.ZwiftProtocol.Button

/** What a controller button (or an on-screen button) can do in MyWhoosh. */
enum class Action(val label: String) {
    NONE("Nichts"),
    SHIFT_UP("Hochschalten"),
    SHIFT_DOWN("Runterschalten"),
    STEER_LEFT("Links lenken (halten)"),
    STEER_RIGHT("Rechts lenken (halten)"),
    UTURN("Umdrehen (U-Turn)"),
    TUCK("Aero-Position"),
    CAMERA("Kamera wechseln"),
    EMOTE_THUMBS("Emote: Daumen hoch"),
    EMOTE_WAVE("Emote: Winken"),
    EMOTE_ELBOW("Emote: Ellbogen"),
    ;

    val isShift get() = this == SHIFT_UP || this == SHIFT_DOWN
    val isSteer get() = this == STEER_LEFT || this == STEER_RIGHT
}

/** App settings stored in SharedPreferences. */
object AppSettings {
    private fun prefs(context: Context) = context.getSharedPreferences("clickshift", Context.MODE_PRIVATE)

    const val KEY_USE_CLICK = "use_click"
    const val KEY_DUAL = "dual"

    /** Use the Zwift Click at all (off = phone-only control). */
    fun useClick(context: Context) = prefs(context).getBoolean(KEY_USE_CLICK, true)
    fun setUseClick(context: Context, value: Boolean) = prefs(context).edit().putBoolean(KEY_USE_CLICK, value).apply()

    /** Connect both pucks (left one may need a Zwift unlock). */
    fun dual(context: Context) = prefs(context).getBoolean(KEY_DUAL, false)
    fun setDual(context: Context, value: Boolean) = prefs(context).edit().putBoolean(KEY_DUAL, value).apply()
}

/** Button → action assignment, stored in the app settings. */
object Keymap {
    /** Buttons of the right Click v2 puck (letters), in display order. */
    val RIGHT_PUCK = listOf(Button.Y, Button.Z, Button.A, Button.B, Button.SHIFT_UP_RIGHT)

    /** Buttons of the left Click v2 puck (arrows), in display order. */
    val LEFT_PUCK = listOf(Button.UP, Button.LEFT, Button.RIGHT, Button.DOWN, Button.SHIFT_UP_LEFT)

    private val DEFAULTS = mapOf(
        Button.Y to Action.SHIFT_UP,
        Button.B to Action.SHIFT_DOWN,
        Button.Z to Action.STEER_LEFT,
        Button.A to Action.STEER_RIGHT,
        Button.SHIFT_UP_RIGHT to Action.NONE,
        Button.UP to Action.SHIFT_UP,
        Button.DOWN to Action.SHIFT_DOWN,
        Button.LEFT to Action.STEER_LEFT,
        Button.RIGHT to Action.STEER_RIGHT,
        Button.SHIFT_UP_LEFT to Action.NONE,
    )

    fun displayName(button: Button): String = when (button) {
        Button.SHIFT_UP_RIGHT -> "Plus"
        Button.SHIFT_UP_LEFT -> "Minus"
        Button.UP -> "▲"
        Button.DOWN -> "▼"
        Button.LEFT -> "◀"
        Button.RIGHT -> "▶"
        else -> button.label
    }

    private fun prefs(context: Context) = context.getSharedPreferences("clickshift", Context.MODE_PRIVATE)

    fun get(context: Context, button: Button): Action {
        val stored = prefs(context).getString("map_${button.name}", null)
        return stored?.let { name -> Action.values().firstOrNull { it.name == name } }
            ?: DEFAULTS[button] ?: Action.NONE
    }

    fun set(context: Context, button: Button, action: Action) {
        prefs(context).edit().putString("map_${button.name}", action.name).apply()
    }

    /**
     * In MyWhoosh, GearShifting "-1" is what riders perceive as shifting up
     * (verified on the bike). "Schaltrichtung umkehren" flips that.
     */
    fun invertShift(context: Context): Boolean = prefs(context).getBoolean("invert_shift", false)

    fun setInvertShift(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean("invert_shift", value).apply()
    }

    /** Value sent to MyWhoosh for a shift action. */
    fun gearValue(context: Context, action: Action): Int {
        val up = if (invertShift(context)) 1 else -1
        return if (action == Action.SHIFT_UP) up else -up
    }
}
