package de.clickshift.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.clickshift.app.Action
import de.clickshift.app.ControllerInfo
import de.clickshift.app.FoundDevice
import de.clickshift.app.Keymap
import de.clickshift.app.ZwiftProtocol

/** Immutable copy of everything the screens show. */
data class UiState(
    val running: Boolean,
    val scanning: Boolean,
    val useClick: Boolean,
    val dual: Boolean,
    val invertShift: Boolean,
    val controllers: List<ControllerInfo>,
    val devices: List<FoundDevice>,
    val savedDevices: Set<String>,
    val linkStatus: String,
    val linkClient: String?,
    val phoneIp: String?,
    val lastButtons: String,
    val lastAction: String,
    val shiftsUp: Int,
    val shiftsDown: Int,
    val log: List<String>,
    val keymap: Map<ZwiftProtocol.Button, Action>,
) {
    val linkConnected get() = linkClient != null
}

/** Everything the screens can ask the app to do. */
interface UiActions {
    fun start()
    fun stop()
    fun rescan()
    fun forgetDevices()
    fun toggleDevice(address: String)
    fun setUseClick(on: Boolean)
    fun setDual(on: Boolean)
    fun setMapping(button: ZwiftProtocol.Button, action: Action)
    fun setInvertShift(on: Boolean)
    fun press(source: String, action: Action)
    fun release(source: String, action: Action)
    fun copyLog()
}

@Composable
fun App(state: UiState, actions: UiActions, initialTab: Int = 0) {
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    var controlMode by rememberSaveable { mutableStateOf(false) }

    if (controlMode) {
        BackHandler { controlMode = false }
        ControlMode(state, actions, onClose = { controlMode = false })
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                NavigationBarItem(
                    selected = tab == 0, onClick = { tab = 0 },
                    icon = { Icon(Icons.Filled.Home, null) }, label = { Text("Start") },
                )
                NavigationBarItem(
                    selected = tab == 1, onClick = { tab = 1 },
                    icon = { Icon(Icons.Filled.Settings, null) }, label = { Text("Einstellungen") },
                )
                NavigationBarItem(
                    selected = tab == 2, onClick = { tab = 2 },
                    icon = { Icon(Icons.Filled.Info, null) }, label = { Text("Hilfe & Protokoll") },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> HomeScreen(state, actions, openControl = {
                    if (!state.running) actions.start()
                    controlMode = true
                })
                1 -> SettingsScreen(state, actions)
                else -> LogScreen(state, actions)
            }
        }
    }
}

// ====================================================================== Start

@Composable
private fun HomeScreen(state: UiState, actions: UiActions, openControl: () -> Unit) {
    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(Modifier.padding(top = 12.dp, bottom = 4.dp)) {
                Text("ClickShift", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
                Text(
                    "Virtuelles Schalten für MyWhoosh",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        item {
            Button(
                onClick = { if (state.running) actions.stop() else actions.start() },
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(20.dp),
                colors = if (state.running) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(if (state.running) "Stoppen" else "Starten", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
        }

        item {
            StatusCard(
                title = "MyWhoosh",
                color = when {
                    !state.running -> Off
                    state.linkConnected -> Ok
                    state.linkStatus.startsWith("Fehler") -> Bad
                    else -> Wait
                },
                status = when {
                    !state.running -> "Nicht gestartet"
                    state.linkConnected -> "Verbunden"
                    else -> state.linkStatus
                },
                detail = buildString {
                    state.linkClient?.let { append("MyWhoosh-Gerät: $it\n") }
                    append("Dieses Handy: ${state.phoneIp ?: "kein WLAN?"}")
                },
            )
        }

        item { ControllerCard(state) }

        item {
            Button(
                onClick = openControl,
                modifier = Modifier.fillMaxWidth().height(72.dp),
                shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                ),
            ) {
                Icon(Icons.Filled.PlayArrow, null, Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Column {
                    Text("Steuermodus", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text("Schalten & Lenken übers Handy", fontSize = 13.sp)
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Hoch", state.shiftsUp.toString(), Modifier.weight(1f))
                StatTile("Runter", state.shiftsDown.toString(), Modifier.weight(1f))
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    LabelValue("Zuletzt gedrückt", state.lastButtons)
                    Spacer(Modifier.height(8.dp))
                    LabelValue("Zuletzt gesendet", state.lastAction)
                }
            }
        }
    }
}

@Composable
private fun ControllerCard(state: UiState) {
    val color: Color
    val status: String
    when {
        !state.useClick -> { color = Off; status = "Aus – Steuerung übers Handy" }
        !state.running -> { color = Off; status = "Nicht gestartet" }
        state.controllers.isEmpty() -> { color = Wait; status = if (state.scanning) "Suche … Taste am Click drücken" else "Kein Gerät – in den Einstellungen suchen" }
        state.controllers.all { it.ready } -> { color = Ok; status = "Bereit" }
        else -> { color = Wait; status = "Verbinde …" }
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(color)
                Spacer(Modifier.width(10.dp))
                Text("Zwift Click", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(6.dp))
            Text(status, style = MaterialTheme.typography.bodyLarge)
            if (state.useClick && state.running) {
                state.controllers.forEach { c ->
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Dot(if (c.ready) Ok else if (c.status.startsWith("Gesperrt")) Bad else Wait, 8.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${c.name.replaceFirstChar { it.uppercase() }}: ${c.status}" +
                                (c.battery?.let { " · Akku $it %" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusCard(title: String, color: Color, status: String, detail: String) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(color)
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(6.dp))
            Text(status, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(4.dp))
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Text(value, fontSize = 34.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun LabelValue(label: String, value: String) {
    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    Text(value, style = MaterialTheme.typography.titleMedium)
}

@Composable
fun Dot(color: Color, size: androidx.compose.ui.unit.Dp = 12.dp) {
    Box(Modifier.size(size).background(color, CircleShape))
}

// ================================================================= Settings

@Composable
private fun SettingsScreen(state: UiState, actions: UiActions) {
    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Text("Einstellungen", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 12.dp)) }

        item {
            SectionCard("Controller") {
                SwitchRow(
                    title = "Zwift Click verwenden",
                    subtitle = "Aus = nur Steuerung übers Handy",
                    checked = state.useClick,
                    onChange = actions::setUseClick,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                SwitchRow(
                    title = "Beide Controller (optional)",
                    subtitle = "Links + rechts gleichzeitig. Der linke braucht evtl. eine Freischaltung über die Zwift-App.",
                    checked = state.dual,
                    enabled = state.useClick,
                    onChange = actions::setDual,
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                SwitchRow(
                    title = "Schaltrichtung umkehren",
                    subtitle = "Falls hoch und runter vertauscht sind",
                    checked = state.invertShift,
                    onChange = actions::setInvertShift,
                )
            }
        }

        if (state.useClick) {
            item {
                SectionCard("Geräte") {
                    if (!state.running) {
                        Text("Erst auf der Startseite starten.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else if (state.devices.isEmpty()) {
                        Text(
                            if (state.scanning) "Suche … Taste am Click drücken, damit er aufwacht." else "Keine Geräte gefunden.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.devices.forEach { d -> DeviceRow(d, d.address in state.savedDevices, state.controllers, actions) }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                        FilledTonalButton(onClick = actions::rescan) {
                            Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Neu suchen")
                        }
                        OutlinedButton(onClick = actions::forgetDevices) { Text("Alle vergessen") }
                    }
                }
            }

            item {
                SectionCard("Rechter Controller (Buchstaben)") {
                    Keymap.RIGHT_PUCK.forEach { b -> MappingRow(b, state.keymap[b] ?: Action.NONE, actions) }
                }
            }
            if (state.dual) {
                item {
                    SectionCard("Linker Controller (Pfeile)") {
                        Keymap.LEFT_PUCK.forEach { b -> MappingRow(b, state.keymap[b] ?: Action.NONE, actions) }
                    }
                }
            }
            item {
                Text(
                    "Tipp: Drück eine Taste am Click – auf der Startseite siehst du unter „Zuletzt gedrückt“, welche es ist. Änderungen gelten sofort.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) Color.Unspecified else Off)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun DeviceRow(d: FoundDevice, selected: Boolean, controllers: List<ControllerInfo>, actions: UiActions) {
    val info = controllers.firstOrNull { it.address == d.address }
    Surface(
        onClick = { actions.toggleDevice(d.address) },
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(ZwiftProtocol.deviceTypeLabel(d.deviceType), style = MaterialTheme.typography.bodyLarge)
                Text(
                    info?.status ?: "${d.address} · ${d.rssi} dBm · antippen zum Verbinden",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selected) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun MappingRow(button: ZwiftProtocol.Button, action: Action, actions: UiActions) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(Keymap.displayName(button), fontWeight = FontWeight.Black, fontSize = if (Keymap.displayName(button).length > 2) 12.sp else 18.sp)
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f)) {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                Text(action.label, modifier = Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface)
                Icon(Icons.Filled.ArrowDropDown, null)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                Action.values().forEach { a ->
                    DropdownMenuItem(
                        text = { Text(a.label, fontWeight = if (a == action) FontWeight.Bold else FontWeight.Normal) },
                        onClick = {
                            open = false
                            if (a != action) actions.setMapping(button, a)
                        },
                    )
                }
            }
        }
    }
}

// ====================================================================== Log

@Composable
private fun LogScreen(state: UiState, actions: UiActions) {
    LazyColumn(
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Text("Hilfe", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 12.dp)) }
        item {
            SectionCard("Einmalig") {
                HelpText("1. In MyWhoosh in den Einstellungen Virtual Shifting (und zum Lenken Virtual Steering) einschalten.")
                HelpText("2. In MyWhoosh den echten Kickr koppeln – auch unter „Controllable“.")
                HelpText("3. Falls MyWhoosh ClickShift nicht findet: App „MyWhoosh Link“ einmal verbinden lassen, dann ganz schließen.")
                HelpText("4. Bike Control und die Zwift-App beenden – der Click kann nur mit einer App verbunden sein.")
            }
        }
        item {
            SectionCard("Jedes Mal") {
                HelpText("1. Hier „Starten“ tippen und eine Taste am Click drücken.")
                HelpText("2. MyWhoosh auf dem anderen Gerät starten (gleiches WLAN), auf den Verbindungsbildschirm und dann „Ride“.")
                HelpText("3. Steht bei MyWhoosh „Verbunden“, kann's losgehen – mit dem Click oder im Steuermodus übers Handy.")
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Protokoll", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = actions::copyLog) { Text("Kopieren") }
            }
        }
        if (state.log.isEmpty()) {
            item { Text("Noch keine Einträge.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(state.log) { line ->
            Text(line, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HelpText(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium)
}
