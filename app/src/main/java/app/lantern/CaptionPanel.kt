package app.lantern

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * A caption owns its layout, selected word and scroll position. Old text must not be
 * restored from a Bundle or survive a stop. The outer session owns navigation.
 */
@Composable
internal fun ColumnScope.CaptionPanel(
    line: Caption,
    wide: Boolean,
    short: Boolean,
    notice: String? = null,
    onStudy: (() -> Unit)? = null,
    navigation: (@Composable () -> Unit)? = null
) {
    val example = onStudy == null
    val terms = remember(line) { line.words.filter { it.han.any(Char::isLetterOrDigit) } }
    var selected by remember(line) { mutableIntStateOf(initialWord(terms)) }
    val word = terms.getOrNull(selected)
    val choose: (Int) -> Unit = { index ->
        selected = index
        onStudy?.invoke()
    }
    val dualPane = wide && !short && !example && terms.isNotEmpty()
    Row(if (example) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().weight(1f)) {
        if (dualPane) {
            Dictionary(terms, selected, choose)
            VerticalDivider(color = Rule)
        }
        // FlowRow keeps every pinyin/character pair together during a fold or resize.
        // A long caption can scroll independently of the persistent Stop control.
        val area = Modifier.weight(1f)
        val scroll = remember(line) { androidx.compose.foundation.ScrollState(0) }
        Column(
            modifier = (if (example) area else area.fillMaxHeight().verticalScroll(scroll))
                .padding(horizontal = if (wide) 18.dp else 8.dp, vertical = if (short) 4.dp else 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            if (notice != null) Issue(notice)
            if (terms.isEmpty()) {
                Text(line.chinese, fontSize = 25.sp, lineHeight = 34.sp, textAlign = TextAlign.Center)
            } else {
                Sentence(terms, selected, short, choose)
            }
            if (line.english.isNotBlank()) Text(
                line.english, Modifier.padding(top = if (short) 4.dp else 10.dp),
                fontWeight = FontWeight.Medium, fontSize = if (short) 16.sp else 19.sp,
                lineHeight = if (short) 21.sp else 25.sp, textAlign = TextAlign.Center
            )
            if (word != null) Explanation(word, short)
            if (navigation != null) {
                if (!short) Spacer(Modifier.height(6.dp))
                navigation()
            }
        }
    }
}

private fun initialWord(terms: List<Word>): Int {
    val known = terms.indices.filter { terms[it].meaning.isNotBlank() }
    // Prefer content words over short particles. On a tie, prefer the later
    // expression, so the example naturally opens on 迟到 rather than 我们.
    return known.lastOrNull { terms[it].han.length >= 2 } ?: known.firstOrNull() ?: 0
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Sentence(words: List<Word>, selected: Int, short: Boolean, choose: (Int) -> Unit) {
    val size = when {
        short || words.size > 12 -> 24
        words.size > 6 -> 28
        else -> 33
    }
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        words.forEachIndexed { i, term ->
            val focus = i == selected
            Column(
                Modifier.widthIn(min = 44.dp).clip(RoundedCornerShape(11.dp))
                    .background(if (focus) Highlight else Color.Transparent)
                    .selectable(focus, role = Role.Button) { choose(i) }
                    .padding(horizontal = 6.dp, vertical = if (short) 3.dp else 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    term.pinyin, color = Amber, fontWeight = FontWeight.Medium,
                    fontSize = if (size == 33) 18.sp else 16.sp, lineHeight = 22.sp,
                    textAlign = TextAlign.Center
                )
                Text(term.han, fontSize = size.sp, lineHeight = (size + 7).sp,
                    color = if (focus) Amber else MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Explanation(word: Word, short: Boolean) {
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = Amber, fontWeight = FontWeight.Medium)) {
                append(word.han)
                if (word.pinyin.isNotBlank()) append(" · " + word.pinyin)
            }
            append("  —  ")
            append(word.meaning.ifBlank { "No definition" })
        },
        Modifier.padding(top = if (short) 3.dp else 7.dp), color = Secondary,
        fontSize = if (short) 14.sp else 16.sp, lineHeight = 21.sp, textAlign = TextAlign.Center
    )
}

@Composable
private fun Dictionary(words: List<Word>, selected: Int, choose: (Int) -> Unit) {
    Column(
        Modifier.fillMaxWidth(.32f).fillMaxHeight().verticalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 12.dp)
    ) {
        Text("Dictionary", Modifier.padding(start = 8.dp, bottom = 8.dp),
            fontWeight = FontWeight.Medium, color = Secondary, fontSize = 14.sp)
        words.forEachIndexed { i, word ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (i == selected) Highlight else Color.Transparent)
                    .selectable(i == selected, role = Role.Button) { choose(i) }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(word.han, Modifier.fillMaxWidth(.34f), fontSize = 19.sp, lineHeight = 24.sp,
                    color = if (i == selected) Amber else MaterialTheme.colorScheme.onSurface)
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    if (word.pinyin.isNotBlank()) Text(word.pinyin, color = Amber,
                        fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
                    Text(word.meaning.ifBlank { "No definition" }, color = Secondary,
                        fontSize = 14.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}

@Composable
internal fun LineNavigation(index: Int, count: Int, select: (Int) -> Unit) {
    val live = index == count - 1
    FlowRow(
        horizontalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        Chevron(previous = true, enabled = index > 0) { select(index - 1) }
        Text("${index + 1} of $count", color = Secondary, fontSize = 14.sp)
        Chevron(previous = false, enabled = !live) { select(index + 1) }
        if (!live) TextButton({ select(count - 1) }) { Text("Back to live") }
    }
}

@Composable
private fun Chevron(previous: Boolean, enabled: Boolean, go: () -> Unit) {
    val label = if (previous) "Previous caption" else "Next caption"
    IconButton(go, Modifier.semantics { contentDescription = label }, enabled = enabled) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(20.dp)) {
            val dir = if (previous) 1f else -1f
            val point = Offset(center.x - 3.dp.toPx() * dir, center.y)
            val x = center.x + 3.dp.toPx() * dir
            for (y in listOf(4.dp.toPx(), 16.dp.toPx())) {
                drawLine(color, point, Offset(x, y), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}
