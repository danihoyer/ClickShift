package de.clickshift.app.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.clickshift.app.Action

/** Full-screen remote: big shift buttons, hold-to-steer and a few extras. */
@Composable
fun ControlMode(state: UiState, actions: UiActions, onClose: () -> Unit) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(14.dp),
    ) {
        val landscape = maxWidth > maxHeight
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TopBar(state, onClose)
            if (landscape) {
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ShiftButton(down = true, actions, Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Counter(state, Modifier.fillMaxWidth())
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) { SteerButtons(actions) }
                        Extras(actions)
                    }
                    ShiftButton(down = false, actions, Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Counter(state, Modifier.fillMaxWidth())
                ShiftButton(down = false, actions, Modifier.weight(1.3f).fillMaxWidth())
                ShiftButton(down = true, actions, Modifier.weight(1.3f).fillMaxWidth())
                Row(Modifier.weight(0.6f), horizontalArrangement = Arrangement.spacedBy(12.dp)) { SteerButtons(actions) }
                Extras(actions)
            }
        }
    }
    }
}

@Composable
private fun TopBar(state: UiState, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Schließen") }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Steuermodus", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (state.linkConnected) Ok else if (state.running) Wait else Off, 9.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        state.linkConnected -> "MyWhoosh verbunden"
                        state.running -> "Warte auf MyWhoosh …"
                        else -> "Nicht gestartet"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.useClick && state.controllers.any { it.ready }) {
                    Spacer(Modifier.width(12.dp))
                    Dot(Ok, 9.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Click aktiv", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun Counter(state: UiState, modifier: Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(state.lastAction, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Text("⬆ ${state.shiftsUp}   ⬇ ${state.shiftsDown}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ShiftButton(down: Boolean, actions: UiActions, modifier: Modifier) {
    HoldButton(
        label = if (down) "RUNTER" else "HOCH",
        icon = if (down) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
        container = if (down) MaterialTheme.colorScheme.surfaceContainerHighest else Orange,
        content = Color.White,
        source = if (down) "ui:down" else "ui:up",
        action = if (down) Action.SHIFT_DOWN else Action.SHIFT_UP,
        actions = actions,
        big = true,
        modifier = modifier,
    )
}

@Composable
private fun RowScope.SteerButtons(actions: UiActions) {
    HoldButton(
        label = "Links", icon = Icons.Filled.KeyboardArrowLeft,
        container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer,
        source = "ui:left", action = Action.STEER_LEFT, actions = actions, big = false,
        modifier = Modifier.weight(1f).fillMaxHeight(),
    )
    HoldButton(
        label = "Rechts", icon = Icons.Filled.KeyboardArrowRight,
        container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer,
        source = "ui:right", action = Action.STEER_RIGHT, actions = actions, big = false,
        modifier = Modifier.weight(1f).fillMaxHeight(),
    )
}

@Composable
private fun Extras(actions: UiActions) {
    Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(
            "U-Turn" to Action.UTURN,
            "Kamera" to Action.CAMERA,
            "Aero" to Action.TUCK,
            "👍" to Action.EMOTE_THUMBS,
        ).forEach { (label, action) ->
            HoldButton(
                label = label, icon = null,
                container = MaterialTheme.colorScheme.surfaceContainerHigh, content = MaterialTheme.colorScheme.onSurface,
                source = "ui:${action.name}", action = action, actions = actions, big = false,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

/**
 * A large button that reports press and release separately, so shifting
 * repeats while held and steering lasts as long as the finger stays down.
 */
@Composable
private fun HoldButton(
    label: String,
    icon: ImageVector?,
    container: Color,
    content: Color,
    source: String,
    action: Action,
    actions: UiActions,
    big: Boolean,
    modifier: Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val view = LocalView.current
    val scale by animateFloatAsState(if (pressed) 0.96f else 1f, label = "press")
    Box(
        modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(if (big) 32.dp else 20.dp))
            .background(if (pressed) container.copy(alpha = 0.65f) else container)
            .pointerInput(source, action) {
                detectTapGestures(onPress = {
                    pressed = true
                    view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    actions.press(source, action)
                    try {
                        awaitRelease()
                    } finally {
                        pressed = false
                        actions.release(source, action)
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) {
                Icon(icon, null, tint = content, modifier = Modifier.size(if (big) 110.dp else 40.dp))
            }
            Text(
                label,
                color = content,
                fontSize = if (big) 30.sp else 16.sp,
                fontWeight = if (big) FontWeight.Black else FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
    }
}
