// Root composable and the single overview screen.
package dev.adamve.ynfo.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.adamve.ynfo.app.theme.LocalRetroPalette
import dev.adamve.ynfo.app.theme.RetroShape
import dev.adamve.ynfo.app.theme.RetroTheme
import dev.adamve.ynfo.app.ui.GlowPanel
import dev.adamve.ynfo.app.ui.LedDot
import dev.adamve.ynfo.app.ui.RetroButton
import dev.adamve.ynfo.app.ui.RetroChip
import dev.adamve.ynfo.app.ui.RetroInput
import dev.adamve.ynfo.app.ui.ScanlineOverlay
import dev.adamve.ynfo.app.ui.systemBarsPadding
import dev.adamve.ynfo.domain.AlgoCatalog
import dev.adamve.ynfo.domain.AppletReportView
import dev.adamve.ynfo.domain.AppletStatus
import dev.adamve.ynfo.domain.AppletType
import dev.adamve.ynfo.domain.Finding
import dev.adamve.ynfo.domain.KeySnapshot
import dev.adamve.ynfo.domain.RsaCatalog
import dev.adamve.ynfo.domain.Severity
import dev.adamve.ynfo.domain.WeaknessRules
import dev.adamve.ynfo.domain.isAlgoSelected
import dev.adamve.ynfo.domain.isRsaSelected
import dev.adamve.ynfo.domain.pickerOptions
import dev.adamve.ynfo.domain.reportFor
import dev.adamve.ynfo.domain.toggleAlgo
import dev.adamve.ynfo.domain.toggleRsa
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun YnfoApplication() {
    RetroTheme {
        val bars = systemBarsPadding()
        Box(Modifier.fillMaxSize().background(LocalRetroPalette.current.background)) {
            val viewModel: OverviewViewModel = koinViewModel()
            val state by viewModel.state.collectAsState()
            // Background and scanlines stay full-bleed; only the content pads
            // clear of the status/navigation bars (edge-to-edge on Android).
            Box(Modifier.fillMaxSize().padding(bars)) {
                MainScreen(
                    state = state,
                    onSelectDevice = viewModel::selectDevice,
                    onRescan = viewModel::rescanNow,
                    onUnlockRequest = viewModel::requestUnlock,
                    onUnlockDismiss = viewModel::dismissUnlock,
                    onSecretSubmit = viewModel::submitSecret,
                    onSettingsToggle = viewModel::toggleSettings,
                    onRulesSave = viewModel::saveRules,
                )
            }
            ScanlineOverlay()
        }
    }
}

@Composable
private fun MainScreen(
    state: UiState,
    onSelectDevice: (String) -> Unit,
    onRescan: () -> Unit,
    onUnlockRequest: (AppletType) -> Unit,
    onUnlockDismiss: () -> Unit,
    onSecretSubmit: (AppletType, String) -> Unit,
    onSettingsToggle: (Boolean) -> Unit,
    onRulesSave: (WeaknessRules) -> Unit,
) {
    val palette = LocalRetroPalette.current
    var findingsOpen by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth <= COMPACT_WIDTH
        Column(Modifier.fillMaxSize()) {
            HeaderBar(onRescan = onRescan, onSettings = { onSettingsToggle(true) }, compact = compact)
            if (state.devices.size > 1) {
                DeviceTabs(state = state, onSelect = onSelectDevice)
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                ) {
                    KeyOverview(
                        snapshot = state.snapshot,
                        reading = state.reading,
                        findings = state.findings,
                        rules = state.rules,
                        onUnlockRequest = onUnlockRequest,
                    )
                }
                if (!compact) {
                    Box(
                        Modifier
                            .width(340.dp)
                            .fillMaxHeight()
                            .border(width = 1.dp, color = palette.gridLine)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                    ) {
                        FindingsPanel(state.findings)
                    }
                }
            }
            StatusBar(
                text = state.statusLine,
                findingCount = state.findings.size,
                compact = compact,
                onFindings = { findingsOpen = true },
            )
        }
        if (compact && findingsOpen) {
            FindingsDialog(findings = state.findings, onDismiss = { findingsOpen = false })
        }
    }

    state.unlockingFor?.let { applet ->
        UnlockDialog(
            applet,
            error = state.unlockError,
            onDismiss = onUnlockDismiss,
            onSubmit = { onSecretSubmit(applet, it) },
        )
    }
    if (state.showSettings) {
        SettingsDialog(current = state.rules, onCancel = { onSettingsToggle(false) }, onSave = {
            onRulesSave(it)
            onSettingsToggle(false)
        })
    }
}

@Composable
private fun HeaderBar(
    onRescan: () -> Unit,
    onSettings: () -> Unit,
    compact: Boolean,
) {
    val palette = LocalRetroPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(palette.panel)
            .border(width = 1.dp, color = palette.gridLine)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "▚ YNFO",
            color = palette.cyan,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            letterSpacing = 6.sp,
        )
        if (!compact) {
            Spacer(Modifier.width(10.dp))
            Text(
                "// OVERVIEW",
                color = palette.cyanDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                letterSpacing = 3.sp,
            )
        }
        Spacer(Modifier.weight(1f))
        RetroButton("RESCAN") { onRescan() }
        Spacer(Modifier.width(8.dp))
        RetroButton("RULES") { onSettings() }
    }
}

@Composable
private fun DeviceTabs(
    state: UiState,
    onSelect: (String) -> Unit,
) {
    val palette = LocalRetroPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(palette.background)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.devices.forEach { device ->
            val selected = device.id == state.selectedId
            Box(
                Modifier
                    .border(1.dp, if (selected) palette.cyan else palette.gridLine, RetroShape)
                    .background(if (selected) palette.cyan.copy(alpha = 0.12f) else palette.panel, RetroShape)
                    .clickable { onSelect(device.id) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    "${if (selected) "▶ " else ""}${device.label}",
                    color = if (selected) palette.cyan else palette.cyanDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun KeyOverview(
    snapshot: KeySnapshot?,
    reading: Boolean,
    findings: List<Finding>,
    rules: WeaknessRules,
    onUnlockRequest: (AppletType) -> Unit,
) {
    val palette = LocalRetroPalette.current
    if (snapshot == null) {
        GlowPanel(Modifier.fillMaxWidth()) {
            Text(
                if (reading) "> SCANNING ........." else "> NO KEY DETECTED - INSERT A SECURITY KEY OR TAP NFC",
                color = palette.cyan,
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                letterSpacing = 2.sp,
            )
        }
        return
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val twoColumns = maxWidth > COMPACT_WIDTH
        val cards = @Composable { type: AppletType ->
            AppletCard(
                type = type,
                snapshot = snapshot,
                findings = findings,
                rules = rules,
                onUnlockRequest = onUnlockRequest,
            )
        }
        if (twoColumns) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IdentityPanel(snapshot)
                listOf(
                    listOf(AppletType.OATH, AppletType.OPENPGP),
                    listOf(AppletType.PIV, AppletType.FIDO),
                    listOf(AppletType.OTP),
                ).forEach { rowTypes ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        rowTypes.forEach { type ->
                            Box(Modifier.weight(1f)) { cards(type) }
                        }
                        // pad trailing odd cell
                        if (rowTypes.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                IdentityPanel(snapshot)
                listOf(AppletType.OATH, AppletType.OPENPGP, AppletType.PIV, AppletType.FIDO, AppletType.OTP)
                    .forEach { cards(it) }
            }
        }
    }
}

@Composable
private fun IdentityPanel(snapshot: KeySnapshot) {
    val palette = LocalRetroPalette.current
    val id = snapshot.identity
    GlowPanel(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "◆ DEVICE",
                color = palette.cyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                letterSpacing = 3.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                id?.transport?.name ?: "?",
                color = palette.cyanDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
        }
        Spacer(Modifier.height(8.dp))
        InfoRow("MODEL", id?.name ?: "?")
        InfoRow("SERIAL", id?.serialNumber?.toString() ?: "hidden")
        InfoRow("FIRMWARE", id?.firmwareVersion ?: "?")
        InfoRow("FORM FACTOR", id?.formFactor ?: "?")
        id?.partNumber?.let { InfoRow("PART", it) }
        InfoRow(
            "CONFIG",
            when (id?.configLocked) {
                true -> "LOCKED"
                false -> "UNLOCKED"
                null -> "?"
            },
        )
        listOf("USB" to id?.usbEnabledCapabilities, "NFC" to id?.nfcEnabledCapabilities)
            .filter { !it.second.isNullOrEmpty() }
            .forEach { [label, caps] ->
                Spacer(Modifier.height(6.dp))
                Text(
                    "$label CAPABILITIES",
                    color = palette.cyanDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 2.sp,
                )
                Spacer(Modifier.height(4.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    caps?.forEach { cap ->
                        RetroChip(cap, color = if (cap.endsWith("(disabled)")) palette.unavailable else palette.ok)
                    }
                }
            }
    }
}

@Composable
private fun AppletCard(
    type: AppletType,
    snapshot: KeySnapshot,
    findings: List<Finding>,
    rules: WeaknessRules,
    onUnlockRequest: (AppletType) -> Unit,
) {
    val palette = LocalRetroPalette.current
    val view = snapshot.reportFor(type, rules)
    val own = findings.filter { it.applet == type }
    val worst = own.maxOfOrNull { it.severity }
    // Colour reflects problems, not lock state: a sealed-but-healthy applet is
    // green like any other OK one; yellow/red only when findings say so.
    val accent =
        when {
            view.status == AppletStatus.UNAVAILABLE -> palette.unavailable
            worst == Severity.CRITICAL -> palette.critical
            worst == Severity.WARNING -> palette.warning
            view.status == AppletStatus.ERROR -> palette.critical
            else -> palette.ok
        }
    GlowPanel(Modifier.fillMaxWidth(), accent = accent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "◈ ${type.name}",
                color = palette.cyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                letterSpacing = 3.sp,
            )
            Spacer(Modifier.weight(1f))
            if (own.isNotEmpty()) {
                RetroChip("⚠ ${own.size}", color = accent)
                Spacer(Modifier.width(6.dp))
            }
            LedDot(accent, view.status.name)
        }
        Spacer(Modifier.height(8.dp))
        AppletBody(view, onUnlockRequest)
    }
}

@Composable
private fun AppletBody(
    view: AppletReportView,
    onUnlockRequest: (AppletType) -> Unit,
) {
    val palette = LocalRetroPalette.current
    if (view.status == AppletStatus.UNAVAILABLE) {
        MonoText("applet not available on this key/transport", palette.unavailable)
        return
    }

    view.lines.forEach { [label, value] -> InfoRow(label, value) }
    if (view.items.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        view.items.forEach { item ->
            MonoText("· ${item.text}", if (item.weak) palette.warning else palette.text)
        }
    }
    view.note?.let {
        Spacer(Modifier.height(6.dp))
        MonoText("! $it", palette.warning)
    }

    // PIN-gated content still sealed, a read that may succeed with credentials,
    // or an applet whose PIN session is simply not open yet (PIV).
    val offerUnlock =
        view.lockedContentHidden ||
            view.pinEntryAvailable ||
            (view.status == AppletStatus.ERROR && view.type in UNLOCKABLE_APPLETS)
    if (offerUnlock) {
        Spacer(Modifier.height(8.dp))
        if (view.lockedContentHidden) {
            // Sealed is a healthy state, not a problem - keep it neutral.
            MonoText("protected content sealed", palette.cyanDim)
        }
        RetroButton(if (view.type == AppletType.FIDO) "ENTER FIDO PIN - LIST ACCOUNTS" else "ENTER PIN / PASSWORD") {
            onUnlockRequest(view.type)
        }
    }
}

private val UNLOCKABLE_APPLETS = setOf(AppletType.OATH, AppletType.OPENPGP, AppletType.PIV, AppletType.FIDO)

/** Below this width the findings sidebar collapses into a status-bar button. */
private val COMPACT_WIDTH = 760.dp

@Composable
private fun FindingsPanel(findings: List<Finding>) {
    val palette = LocalRetroPalette.current
    // Single Column root: the call site hosts this inside a Box, which would
    // otherwise stack the header and list on top of each other.
    Column(Modifier.fillMaxWidth()) {
        Text(
            "⚠ WEAKNESS REPORT",
            color = palette.cyan,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
            letterSpacing = 3.sp,
        )
        Spacer(Modifier.height(10.dp))
        if (findings.isEmpty()) {
            MonoText("> no weaknesses detected under current rules", palette.ok)
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                findings.forEach { finding ->
                    val color =
                        when (finding.severity) {
                            Severity.CRITICAL -> palette.critical
                            Severity.WARNING -> palette.warning
                            Severity.INFO -> palette.cyanDim
                        }
                    GlowPanel(Modifier.fillMaxWidth(), accent = color) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                finding.severity.name,
                                color = color,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 10.sp,
                                letterSpacing = 2.sp,
                            )
                            finding.applet?.let {
                                Spacer(Modifier.width(6.dp))
                                RetroChip(it.name, color = color)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        MonoText(finding.message, color)
                    }
                }
            }
        }
    }
}

@Composable
private fun UnlockDialog(
    applet: AppletType,
    error: String?,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    val palette = LocalRetroPalette.current
    var value by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        GlowPanel(Modifier.fillMaxWidth().widthIn(max = 420.dp)) {
            Text(
                "◈ AUTHENTICATE ${applet.name}",
                color = palette.cyan,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                letterSpacing = 3.sp,
            )
            Spacer(Modifier.height(10.dp))
            RetroInput(
                value = value,
                onValueChange = { value = it },
                password = true,
                autoFocus = true,
                onSubmit = { if (value.isNotBlank()) onSubmit(value) },
            )
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                MonoText("! $error", palette.critical)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RetroButton("AUTHENTICATE", enabled = value.isNotBlank()) { onSubmit(value) }
                RetroButton("ABORT") { onDismiss() }
            }
        }
    }
}

@Composable
private fun SettingsDialog(
    current: WeaknessRules,
    onCancel: () -> Unit,
    onSave: (WeaknessRules) -> Unit,
) {
    val palette = LocalRetroPalette.current
    var rules by remember { mutableStateOf(current) }
    Dialog(onDismissRequest = onCancel) {
        GlowPanel(Modifier.fillMaxWidth().widthIn(max = 520.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "⚙ WEAKNESS RULES",
                    color = palette.cyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    letterSpacing = 3.sp,
                )
                Spacer(Modifier.height(12.dp))
                RuleToggle(
                    "flag missing PIN/password",
                    rules.flagMissingPin,
                ) { rules = rules.copy(flagMissingPin = it) }
                RuleToggle("flag factory-default PIN", rules.flagDefaultPin) { rules = rules.copy(flagDefaultPin = it) }
                RuleToggle("probe default PINs actively (uses retries)", rules.probeDefaultPin) {
                    rules =
                        rules.copy(probeDefaultPin = it)
                }
                RuleToggle("flag OATH HMAC-SHA1 credentials", rules.flagOathSha1) {
                    rules =
                        rules.copy(flagOathSha1 = it)
                }
                RuleToggle("flag U2F-only FIDO", rules.flagFidoU2fOnly) { rules = rules.copy(flagFidoU2fOnly = it) }
                RuleToggle("flag weak passkey algorithms", rules.flagPasskeyWeakAlgo) {
                    rules =
                        rules.copy(flagPasskeyWeakAlgo = it)
                }
                RuleToggle("flag empty applets (info)", rules.flagEmptyApplets) {
                    rules =
                        rules.copy(flagEmptyApplets = it)
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "WEAK ALGORITHMS · TAP TOGGLE",
                    color = palette.cyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "RSA (MODULUS BITS)",
                    color = palette.cyanDim,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                    letterSpacing = 2.sp,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RsaCatalog.sizes.forEach { bits ->
                        val selected = rules.isRsaSelected(bits)
                        RetroChip(
                            text = "RSA-$bits",
                            color = if (selected) palette.warning else palette.unavailable,
                            modifier = Modifier.clickable { rules = rules.toggleRsa(bits) },
                        )
                    }
                }
                AlgoCatalog.grouped(rules.pickerOptions()).forEach { [group, opts] ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        group.uppercase(),
                        color = palette.cyanDim,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        letterSpacing = 2.sp,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        opts.forEach { opt ->
                            val selected = rules.isAlgoSelected(opt)
                            RetroChip(
                                text = opt.label,
                                color = if (selected) palette.warning else palette.unavailable,
                                modifier = Modifier.clickable { rules = rules.toggleAlgo(opt) },
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RetroButton("SAVE") { onSave(rules) }
                RetroButton("CANCEL") { onCancel() }
            }
        }
    }
}

@Composable
private fun RuleToggle(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val palette = LocalRetroPalette.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clickable { onChange(!checked) }.padding(vertical = 2.dp),
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onChange,
            colors =
                CheckboxDefaults.colors(
                    checkedColor = palette.cyan,
                    uncheckedColor = palette.cyanDim,
                    checkmarkColor = palette.background,
                ),
        )
        MonoText(label, palette.text)
    }
}

@Composable
private fun StatusBar(
    text: String,
    findingCount: Int,
    compact: Boolean,
    onFindings: () -> Unit,
) {
    val palette = LocalRetroPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(palette.panel)
            .border(width = 1.dp, color = palette.gridLine)
            .padding(horizontal = 14.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$text ▮",
            color = palette.cyan,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            letterSpacing = 1.sp,
            // Long status text (raw device ids, scan failures) must shrink and
            // truncate instead of squeezing the findings counter into a
            // one-character-per-line column on narrow screens.
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(8.dp))
        if (compact) {
            // No sidebar on narrow screens: the counter itself opens the report.
            RetroChip(
                text = "⚠ FINDINGS: $findingCount",
                color = if (findingCount > 0) palette.warning else palette.cyanDim,
                modifier = Modifier.clickable { onFindings() },
            )
        } else {
            Text(
                "FINDINGS: $findingCount",
                color = if (findingCount > 0) palette.warning else palette.cyanDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                letterSpacing = 2.sp,
            )
        }
    }
}

/** Weakness report as an overlay for compact layouts, where no sidebar exists. */
@Composable
private fun FindingsDialog(
    findings: List<Finding>,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        GlowPanel(Modifier.widthIn(max = 420.dp)) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FindingsPanel(findings)
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                RetroButton("CLOSE") { onDismiss() }
            }
        }
    }
}

@Composable
private fun InfoRow(
    label: String,
    value: String,
) {
    val palette = LocalRetroPalette.current
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(
            label.padEnd(14),
            color = palette.cyanDim,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
        )
        Text(value, color = palette.text, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
    }
}

@Composable
private fun MonoText(
    text: String,
    color: androidx.compose.ui.graphics.Color,
) {
    Text(text, color = color, fontFamily = FontFamily.Monospace, fontSize = 12.sp)
}
