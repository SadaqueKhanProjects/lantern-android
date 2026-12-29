package app.lantern

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Amber = Color(0xFFFFC169)
internal val Highlight = Color(0xFF483423)
internal val Secondary = Color(0xFFCCC3BC)
internal val Rule = Color(0xFF413B37)
private val Paper = Color(0xFF201E1D)
private val Ink = Color(0xFFFFFBF6)
private val palette = darkColorScheme(
    primary = Amber, onPrimary = Color(0xFF371F00), surface = Paper, onSurface = Ink,
    background = Paper, onBackground = Ink, onSurfaceVariant = Secondary,
    surfaceContainerHigh = Color(0xFF342F2C)
)

@Composable
fun LanternScreen(
    state: UiState,
    onStart: (mic: Boolean, speed: Int) -> Unit,
    onStop: () -> Unit,
    onFloat: () -> Unit,
    onContinue: () -> Unit
) {
    MaterialTheme(colorScheme = palette) {
        Surface(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.safeDrawingPadding()) {
                val height = maxHeight
                val short = height < 285.dp
                val wide = maxWidth >= 620.dp
                Column(Modifier.fillMaxSize()) {
                    if (state.active) {
                        Listening(state, wide, short, onFloat, onStop)
                    } else {
                        if (height >= 224.dp) Header()
                        Setup(state, wide, height, onStart)
                    }
                }
            }
        }
        if (state.active && state.checkIn) {
            AlertDialog(
                onDismissRequest = {},
                title = { Text("Still watching?") },
                text = { Text("Keep listening for another hour? Lantern will stop automatically if you don’t respond.") },
                confirmButton = { TextButton(onContinue) { Text("Keep listening") } },
                dismissButton = { TextButton(onStop) { Text("Stop listening") } }
            )
        }
    }
}

@Composable
private fun ColumnScope.Listening(
    state: UiState,
    wide: Boolean,
    short: Boolean,
    onFloat: () -> Unit,
    onStop: () -> Unit
) {
    // Keep a reference to the selected line only while it belongs to the live ring.
    // Identical spoken sentences can occur twice and must remain independently selectable.
    val lines = state.lines
    var held by remember { mutableStateOf<Caption?>(null, referentialEqualityPolicy()) }
    val heldIndex = lines.indexOfFirst { it === held }
    val index = if (heldIndex < 0) lines.lastIndex else heldIndex
    val line = lines.getOrNull(index)
    LaunchedEffect(heldIndex) { if (heldIndex < 0) held = null }
    val language = when (line?.language) {
        "en" -> "English audio"
        "zh" -> "Mandarin audio"
        "ko" -> "Korean audio"
        else -> "Device audio"
    }
    Header(if (state.mic) "Microphone" else language, state.floating, onFloat, onStop)
    if (line == null) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 400.dp).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                if (!short) {
                    SoundWave()
                    Spacer(Modifier.height(16.dp))
                }
                Text(state.status.ifBlank { "Listening for dialogue…" }, fontSize = 19.sp,
                    lineHeight = 25.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.Medium)
                if (state.error != null) Issue(state.error)
                else if (!short) Text(
                    if (state.mic) "Play dialogue through a speaker."
                    else "Start a video in split screen or float Lantern over your player.",
                    Modifier.padding(top = 8.dp), textAlign = TextAlign.Center, color = Secondary
                )
            }
        }
    } else {
        val notice = state.error ?: state.status.takeIf {
            it.isNotBlank() && it != "Listening" && it != "Listening for dialogue…"
        }
        // Keep selection while the held line moves through the ring. A new occurrence
        // of identical words must start with its own selection and scroll position.
        key(state.sequence - lines.lastIndex + index) {
            CaptionPanel(
                line, wide, short, notice = notice, onStudy = { held = line },
                navigation = if (lines.size < 2) null else {
                    {
                        LineNavigation(index, lines.size) { target ->
                            held = lines.getOrNull(target).takeUnless { target == lines.lastIndex }
                        }
                    }
                }
            )
        }
    }
}

@Composable
private fun Header(
    source: String? = null,
    floating: Boolean = false,
    onFloat: (() -> Unit)? = null,
    onStop: (() -> Unit)? = null
) {
    BoxWithConstraints {
        val narrow = maxWidth < 330.dp
        Row(Modifier.fillMaxWidth().heightIn(min = if (narrow) 48.dp else 56.dp)
            .padding(start = if (narrow) 8.dp else 16.dp, end = if (onStop != null) 6.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.lantern), "Lantern", Modifier.size(28.dp))
            if (!narrow || source == null) Text("Lantern", Modifier.padding(start = 6.dp),
                fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1)
            Text(source ?: "Offline", Modifier.weight(1f).padding(horizontal = 8.dp),
                color = Secondary, textAlign = TextAlign.End, maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
            if (onFloat != null) IconButton(onClick = onFloat) {
                val label = if (floating) "Close floating captions" else "Float captions"
                Canvas(Modifier.size(22.dp).semantics { contentDescription = label }) {
                    drawRoundRect(Amber, Offset(1.dp.toPx(), 3.dp.toPx()),
                        Size(20.dp.toPx(), 16.dp.toPx()), CornerRadius(3.dp.toPx()), Stroke(1.6.dp.toPx()))
                    drawRoundRect(Amber, Offset(10.dp.toPx(), 10.dp.toPx()),
                        Size(8.dp.toPx(), 6.dp.toPx()), CornerRadius(1.dp.toPx()))
                }
            }
            if (onStop != null) IconButton(onClick = onStop,
                modifier = Modifier.semantics { contentDescription = "Stop listening" }) {
                Box(Modifier.size(31.dp).background(Highlight, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(12.dp).background(Amber, RoundedCornerShape(2.dp)))
                }
            }
        }
    }
    HorizontalDivider(color = Rule)
}

@Composable
private fun SoundWave() {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        for (bar in listOf(8, 16, 24, 14, 34, 24, 12)) {
            Spacer(Modifier.size(4.dp, bar.dp).clip(CircleShape).background(Amber))
        }
    }
}

@Composable
internal fun Issue(text: String) {
    Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        color = Amber, fontSize = 14.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
}

// This example is rendered only before listening. It never enters the audio pipeline.
private val preview = Caption(
    "en", "我们快迟到了。", "We’re running late.",
    listOf(
        Word("我们", "wǒmen", "we"), Word("快", "kuài", "about to"),
        Word("迟到", "chídào", "to be late"), Word("了", "le", "a change of situation")
    )
)

@Composable
private fun Setup(
    state: UiState,
    wide: Boolean,
    height: androidx.compose.ui.unit.Dp,
    onStart: (Boolean, Int) -> Unit
) {
    // Retain setup choices across rotation while waiting for consent. A new session starts at 1×.
    var mic by rememberSaveable { mutableStateOf(state.mic) }
    var speed by rememberSaveable { mutableIntStateOf(100) }
    val compact = height < 320.dp
    if (wide && height < 300.dp) {
        Row(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { SourceChoice(mic) { mic = it } }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Start(mic, speed, { speed = it }, onStart)
                if (state.error != null) Issue(state.error)
            }
        }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = if (wide) 24.dp else 16.dp, vertical = if (compact) 8.dp else 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        if (height >= 560.dp && state.error == null) {
            Text("Tap a word to preview", color = Secondary, fontSize = 14.sp)
            Spacer(Modifier.height(12.dp))
            CaptionPanel(preview, wide, short = false)
            Spacer(Modifier.height(24.dp))
            HorizontalDivider(Modifier.widthIn(max = 460.dp), color = Rule)
            Spacer(Modifier.height(24.dp))
        }
        Column(Modifier.widthIn(max = 460.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
            if (height >= 370.dp && height < 560.dp && state.error == null) {
                Text("What are you listening to?", fontSize = 21.sp, fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center)
            }
            SourceChoice(mic) { mic = it }
            if (state.error != null) Issue(state.error)
            else if (!compact || mic) {
                Text(
                    if (mic) "Uses the microphone to hear nearby speech. Play the video through a speaker."
                    else "Caption videos that allow audio sharing. Android asks for audio access even with the mic off.",
                    fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, color = Secondary
                )
            }
            Start(mic, speed, { speed = it }, onStart)
            if (height >= 440.dp && state.error == null) {
                Text("English, Korean and Mandarin · No saved audio or transcript",
                    color = Secondary, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun SourceChoice(mic: Boolean, select: (Boolean) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        listOf("Device audio", "Microphone").forEachIndexed { i, title ->
            SegmentedButton(
                selected = mic == (i == 1), onClick = { select(i == 1) },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = Highlight, activeContentColor = Amber,
                    activeBorderColor = Amber.copy(alpha = .7f), inactiveBorderColor = Rule,
                    inactiveContentColor = Secondary
                )
            ) { Text(title, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
private fun Start(mic: Boolean, speed: Int, select: (Int) -> Unit, onStart: (Boolean, Int) -> Unit) {
    val start: @Composable (Modifier) -> Unit = { modifier ->
        Button(onClick = { onStart(mic, if (mic) 100 else speed) }, modifier = modifier.heightIn(min = 52.dp),
            shape = RoundedCornerShape(16.dp), contentPadding = PaddingValues(12.dp)) {
            Text("Start listening", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (mic) {
            start(Modifier.fillMaxWidth())
        } else if (maxWidth < 256.dp * LocalDensity.current.fontScale) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                start(Modifier.fillMaxWidth())
                PlayerSpeed(speed, select)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                start(Modifier.weight(1f))
                PlayerSpeed(speed, select)
            }
        }
    }
}

@Composable
private fun PlayerSpeed(speed: Int, select: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = PlaybackSpeed.label(speed)
    Box {
        FilledTonalButton(
            onClick = { expanded = true },
            modifier = Modifier.heightIn(min = 52.dp).semantics { contentDescription = "Player speed $label" },
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = Highlight, contentColor = Amber),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Player speed", fontSize = 12.sp, lineHeight = 15.sp, color = Secondary)
                Text("$label ▾", fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            Text("Match the speed in your video app", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                fontSize = 13.sp, color = Secondary)
            PlaybackSpeed.rates.forEach { rate ->
                DropdownMenuItem(
                    text = { Text(PlaybackSpeed.label(rate), color = if (rate == speed) Amber else Ink) },
                    onClick = {
                        select(rate)
                        expanded = false
                    },
                    trailingIcon = { if (rate == speed) Text("✓", color = Amber) }
                )
            }
        }
    }
}
