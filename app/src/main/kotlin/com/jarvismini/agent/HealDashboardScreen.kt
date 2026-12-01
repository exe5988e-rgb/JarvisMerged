package com.jarvismini.agent

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jarvismini.ui.theme.GlassSurface
import com.jarvismini.ui.theme.JarvisRadius
import com.jarvismini.ui.theme.JarvisType
import com.jarvismini.ui.theme.rememberMotionEnabled

private val Magenta    = Color(0xFFE040FB)
private val DimMagenta = Color(0xFF4A0070)
private val BgDark     = Color(0xFF080810)
private val BgCard     = Color(0xFF0F0A1A)
private val Green      = Color(0xFF00FF88)
private val Red        = Color(0xFFFF4466)
private val Yellow     = Color(0xFFFFCC00)
private val White70    = Color(0xB3FFFFFF)
// Muted text colour; alpha raised from 0x66 (about 3.9:1 on BgCard) to 0x99 (about 7:1) for 4.5:1 text.
private val White40    = Color(0x99FFFFFF)

@Composable
fun HealDashboardScreen(
    onBack: () -> Unit,
    vm:     HealDashboardViewModel = viewModel()
) {
    val state     by vm.state.collectAsState()
    val listState = rememberLazyListState()

    val motionEnabled = rememberMotionEnabled()

    LaunchedEffect(state.logs.size) {
        if (state.logs.isNotEmpty()) {
            // reduced motion / battery saver: jump instead of animating
            if (motionEnabled) listState.animateScrollToItem(state.logs.lastIndex)
            else listState.scrollToItem(state.logs.lastIndex)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(BgDark, Color(0xFF05020F))))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            Spacer(Modifier.height(12.dp))

            // ── Top bar ───────────────────────────────────────────────────────
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, "Back", tint = Magenta)
                }
                Text(
                    "SELF-HEAL",
                    fontSize      = 18.sp,
                    fontWeight    = FontWeight.Light,
                    letterSpacing = 4.sp,
                    color         = Magenta,
                    fontFamily    = FontFamily.Monospace,
                    modifier      = Modifier.semantics { heading() }
                )
                Spacer(Modifier.weight(1f))
                HealStatusDot(online = state.serverOnline, healing = state.healing)
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = { vm.checkServer() }) {
                    Icon(Icons.Default.Refresh, "Refresh", tint = White70, modifier = Modifier.size(18.dp))
                }
            }

            // ── Status banner ─────────────────────────────────────────────────
            if (state.healing || state.done || state.error != null) {
                HealStatusBar(state)
                Spacer(Modifier.height(8.dp))
            }

            // ── Input section ─────────────────────────────────────────────────
            HealInputSection(
                state   = state,
                onTask  = vm::onTaskInput,
                onStart = vm::startHeal,
            )

            Spacer(Modifier.height(8.dp))

            // ── Log header ────────────────────────────────────────────────────
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "HEAL LOG",
                    fontSize      = 11.sp,
                    letterSpacing = 3.sp,
                    // DimMagenta on BgCard is under 2:1; this label is text, so lift it above 4.5:1
                    color         = Magenta.copy(alpha = 0.75f),
                    fontFamily    = FontFamily.Monospace,
                    modifier      = Modifier.semantics { heading() }
                )
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.VolumeUp, null,
                        tint     = if (state.ttsEnabled) Magenta else White40,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(2.dp))
                    Switch(
                        checked         = state.ttsEnabled,
                        onCheckedChange = vm::onTtsToggle,
                        // no fixed height: the M3 Switch then keeps its 48dp touch target
                        modifier        = Modifier.semantics { contentDescription = "Read log aloud" },
                        colors          = SwitchDefaults.colors(
                            checkedThumbColor   = Magenta,
                            checkedTrackColor   = DimMagenta,
                            uncheckedThumbColor = White40,
                            uncheckedTrackColor = BgCard
                        )
                    )
                }
                if (state.logs.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text("${state.logs.size} lines", fontSize = JarvisType.Meta, color = White40, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        onClick        = vm::clearLogs,
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                        modifier       = Modifier.defaultMinSize(minWidth = JarvisType.MinTouchTarget, minHeight = JarvisType.MinTouchTarget)
                    ) {
                        Text("Clear", fontSize = JarvisType.Label, color = White40)
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // ── Log pane ──────────────────────────────────────────────────────
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(BgCard)
                    .border(0.5.dp, DimMagenta.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                    .padding(8.dp)
            ) {
                if (state.logs.isEmpty()) {
                    Text(
                        "No logs yet. Describe the fix and tap Heal.",
                        color      = White40,
                        fontSize   = 12.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier   = Modifier.align(Alignment.Center)
                    )
                } else {
                    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        items(state.logs, key = { it.id }) { log ->
                            HealLogLineRow(log)
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

// ── Supporting private composables ────────────────────────────────────────────

@Composable
private fun HealLogLineRow(log: LogLine) {
    val color = when (log.level) {
        LogLevel.SUCCESS -> Green
        LogLevel.ERROR   -> Red
        LogLevel.WARN    -> Yellow
        LogLevel.SYSTEM  -> Magenta
        LogLevel.STEP    -> Color(0xFF64B5F6)
        LogLevel.INFO    -> White70
    }
    Text(
        text       = log.text,
        color      = color,
        fontSize   = 11.sp,
        fontFamily = FontFamily.Monospace,
        lineHeight = 15.sp,
        modifier   = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp)
    )
}

@Composable
private fun HealStatusBar(state: HealDashboardState) {
    val bg = when {
        state.error != null -> Red.copy(alpha = 0.15f)
        state.done          -> Green.copy(alpha = 0.12f)
        state.healing       -> Magenta.copy(alpha = 0.08f)
        else                -> BgCard
    }
    val text = when {
        state.error != null -> "✗ Error: ${state.error}"
        state.done          -> "✓ Patches applied"
        state.healing       -> "Healing in progress — DevTools is working…"
        else                -> ""
    }
    val textColor = when {
        state.error != null -> Red
        state.done          -> Green
        else                -> Magenta
    }
    if (text.isBlank()) return
    Row(
        Modifier
            .fillMaxWidth()
            // status changes (healing / done / error) are announced
            .semantics { liveRegion = LiveRegionMode.Polite }
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (state.healing) {
            CircularProgressIndicator(modifier = Modifier.size(12.dp), color = Magenta, strokeWidth = 1.5.dp)
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = textColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
    }
}

@Composable
private fun HealInputSection(
    state:   HealDashboardState,
    onTask:  (String) -> Unit,
    onStart: () -> Unit,
) {
    // glass-compose: the fix controls are the one control cluster on this screen (glass);
    // the heal log below is a dense list and stays solid.
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape    = RoundedCornerShape(JarvisRadius.Card),
        tint     = Magenta
    ) {
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        OutlinedTextField(
            value           = state.taskInput,
            onValueChange   = onTask,
            label           = { Text("Describe the fix", color = White40, fontSize = 12.sp) },
            placeholder     = { Text("Fix Gemini Send button missing from screen elements…", color = White40, fontSize = 12.sp, fontFamily = FontFamily.Monospace) },
            modifier        = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            minLines        = 2,
            maxLines        = 5,
            colors          = OutlinedTextFieldDefaults.colors(
                focusedBorderColor   = Magenta,
                unfocusedBorderColor = DimMagenta.copy(alpha = 0.5f),
                cursorColor          = Magenta,
                focusedLabelColor    = Magenta,
            ),
            textStyle = LocalTextStyle.current.copy(
                color      = White70,
                fontSize   = 13.sp,
                fontFamily = FontFamily.Monospace
            )
        )

        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick  = onStart,
                enabled  = state.taskInput.trim().isNotEmpty() && state.serverOnline && !state.healing,
                colors   = ButtonDefaults.buttonColors(
                    containerColor         = Magenta,
                    contentColor           = BgDark,
                    disabledContainerColor = DimMagenta.copy(alpha = 0.3f),
                    disabledContentColor   = White40
                ),
                modifier = Modifier.height(38.dp)
            ) {
                Icon(Icons.Default.Build, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (state.healing) "Healing…" else "Heal", fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        if (!state.serverOnline) {
            Spacer(Modifier.height(6.dp))
            Text(
                "⚠ Agent server offline — run start_jarvis_services.sh on Phone A",
                color = Yellow, fontSize = 12.sp, fontFamily = FontFamily.Monospace
            )
        }
    }
    }
}

@Composable
private fun HealStatusDot(online: Boolean, healing: Boolean) {
    // decorative pulse: composed only while visible and motion is allowed
    val animate = rememberMotionEnabled() && online && healing
    val alpha = if (animate) healDotPulseAlpha() else 1f
    val color = when {
        !online -> Red
        healing -> Magenta.copy(alpha = alpha)
        else    -> Green
    }
    val description = when {
        !online -> "Agent server offline"
        healing -> "Healing in progress"
        else    -> "Agent server online"
    }
    Box(
        Modifier
            .size(10.dp)
            .semantics { contentDescription = description }
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun healDotPulseAlpha(): Float {
    val pulse = rememberInfiniteTransition(label = "pulse")
    val alpha by pulse.animateFloat(
        initialValue  = 0.4f, targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(900), repeatMode = RepeatMode.Reverse),
        label = "dotAlpha"
    )
    return alpha
}
