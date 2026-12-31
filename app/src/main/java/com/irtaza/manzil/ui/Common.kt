package com.irtaza.manzil.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.irtaza.manzil.AppController
import com.irtaza.manzil.data.GlossaryWord
import com.irtaza.manzil.ui.theme.LocalSpacing
import com.irtaza.manzil.ui.theme.UrduFont

/** Top bar with a back button and a title. */
@Composable
fun TopBar(app: AppController, title: String, action: (@Composable () -> Unit)? = null) {
    val sp = LocalSpacing.current
    Row(Modifier.fillMaxWidth().padding(horizontal = sp.s, vertical = sp.xs), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { app.back() }, modifier = Modifier.heightIn(min = sp.minTouch)) { Text("‹ Back") }
        Spacer(Modifier.width(sp.s))
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f), maxLines = 1)
        action?.invoke()
    }
}

/** A full screen with a top bar and scrolling content. */
@Composable
fun Page(app: AppController, title: String, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val sp = LocalSpacing.current
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TopBar(app, title, action)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = sp.screen, vertical = sp.s),
            verticalArrangement = Arrangement.spacedBy(sp.m),
            content = content,
        )
    }
}

@Composable
fun Panel(color: Color = MaterialTheme.colorScheme.primaryContainer, content: @Composable ColumnScope.() -> Unit) {
    val sp = LocalSpacing.current
    Surface(shape = MaterialTheme.shapes.medium, color = color, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(sp.m), verticalArrangement = Arrangement.spacedBy(sp.s), content = content)
    }
}

/** A tappable card row used for menus (title, subtitle, and a small label on the right). */
@Composable
fun MenuCard(title: String, subtitle: String = "", label: String = "", enabled: Boolean = true, onClick: () -> Unit) {
    val sp = LocalSpacing.current
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.medium,
        color = colors.surface, border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
    ) {
        Row(Modifier.padding(sp.m), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            if (label.isNotBlank()) Text(label, style = MaterialTheme.typography.labelMedium, color = colors.primary, textAlign = TextAlign.End)
        }
    }
}

@Composable
fun OptionRow(text: String, border: Color, mark: String, enabled: Boolean, onClick: () -> Unit) {
    val sp = LocalSpacing.current
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(2.dp, border),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        Row(Modifier.padding(horizontal = sp.m, vertical = sp.m), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            if (mark.isNotEmpty()) Text(mark, style = MaterialTheme.typography.titleMedium, color = border)
        }
    }
}

@Composable
fun SmallNote(text: String) {
    val sp = LocalSpacing.current
    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
        Text(text, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(sp.s + sp.xs))
    }
}

/** Urdu text in Nastaliq, right to left. */
@Composable
fun UrduText(text: String, size: Int = 22) {
    Text(
        text,
        style = TextStyle(fontFamily = UrduFont, fontSize = size.sp, lineHeight = (size * 2).sp, textAlign = TextAlign.Right),
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * Body text where difficult words (from the lesson glossary) are underlined.
 * Tapping one shows its Urdu meaning.
 */
@Composable
fun GlossaryText(text: String, glossary: List<GlossaryWord>, style: TextStyle = MaterialTheme.typography.bodyLarge) {
    var shown by remember { mutableStateOf<GlossaryWord?>(null) }
    val linkColor = MaterialTheme.colorScheme.primary
    val annotated: AnnotatedString = remember(text, glossary) {
        if (glossary.isEmpty()) AnnotatedString(text) else buildAnnotatedString {
            val words = glossary.sortedByDescending { it.word.length }
            var i = 0
            val lower = text.lowercase()
            while (i < text.length) {
                val hit = words.firstOrNull { g ->
                    val w = g.word.lowercase()
                    lower.startsWith(w, i) &&
                        (i == 0 || !text[i - 1].isLetter()) &&
                        (i + w.length >= text.length || !text[i + w.length].isLetter())
                }
                if (hit != null) {
                    val end = i + hit.word.length
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = hit.word,
                            styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium)),
                        ) { shown = hit }
                    ) { append(text.substring(i, end)) }
                    i = end
                } else {
                    append(text[i]); i++
                }
            }
        }
    }
    Text(annotated, style = style)
    shown?.let { g -> WordSheet(g) { shown = null } }
}

/** Bottom sheet with the Urdu meaning in Nastaliq, the roman spelling, meaning and a context note. Works offline. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordSheet(g: GlossaryWord, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(g.word, style = MaterialTheme.typography.headlineSmall)
            if (g.urdu.isNotBlank()) UrduText(g.urdu, size = 28)
            if (g.roman.isNotBlank()) Text(g.roman, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            if (g.meaning.isNotBlank()) Text(g.meaning, style = MaterialTheme.typography.bodyLarge)
            if (g.context.isNotBlank()) Text(g.context, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End)) { Text("Close") }
        }
    }
}

fun minutesText(m: Int): String = if (m >= 60 && m % 60 == 0) "${m / 60} h" else if (m > 60) "${m / 60} h ${m % 60} min" else "$m min"
