@file:OptIn(ExperimentalLayoutApi::class)

package com.trydent.lookup.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trydent.lookup.R
import com.trydent.lookup.dict.LookupResult
import com.trydent.lookup.dict.PosGroup
import com.trydent.lookup.dict.Sense
import com.trydent.lookup.dict.Source
import com.trydent.lookup.dict.WordEntry

private const val SENSES_SHOWN = 5

/** The body of one lookup: skeleton, definitions or the nothing-found state. Used by the popup and the main screen. */
@Composable
fun ResultBody(page: Page, actions: ResultActions, modifier: Modifier = Modifier) {
    val r = page.result
    Column(modifier) {
        if (page.online) {
            Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    stringResource(R.string.wiktionary),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        when {
            r == null -> Skeleton()
            r.entries.isEmpty() -> NothingFound(page, r, actions)
            else -> Found(page, r, actions)
        }
    }
}

@Composable
private fun Found(page: Page, r: LookupResult, actions: ResultActions) {
    r.entries.forEachIndexed { i, entry ->
        if (i > 0) HorizontalDivider(Modifier.padding(vertical = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        EntryView(entry, actions)
    }
    Spacer(Modifier.height(20.dp))
    ActionRow(page, r.entries.firstOrNull()?.headword ?: page.query, actions)
    r.onlineError?.let { ErrorLine(it) }
    Attribution(r.source)
}

@Composable
private fun ErrorLine(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun Attribution(source: Source) {
    Text(
        stringResource(if (source == Source.WIKTIONARY) R.string.source_wiktionary else R.string.source_wordnet),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        modifier = Modifier.padding(top = 14.dp),
    )
}

@Composable
private fun ActionRow(page: Page, word: String, actions: ResultActions) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionChip(stringResource(R.string.copy), Icons.Outlined.ContentCopy) { actions.onCopy(word) }
        ActionChip(stringResource(R.string.search_web), Icons.Outlined.Search) { actions.onWebSearch(word) }
        if (page.online) {
            ActionChip(stringResource(R.string.open_in_browser), Icons.AutoMirrored.Outlined.OpenInNew) { actions.onOpenBrowser(word) }
        } else {
            ActionChip(stringResource(R.string.wiktionary), Icons.Outlined.Language) { actions.onWiktionary(word) }
        }
    }
}

@Composable
private fun ActionChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = { Icon(icon, null, Modifier.width(18.dp).height(18.dp)) },
    )
}

@Composable
private fun NothingFound(page: Page, r: LookupResult, actions: ResultActions) {
    val multi = r.suggestions.isNotEmpty() && page.query.trim().contains(' ')
    val shown = r.query.ifBlank { page.query }
    Text(
        if (multi) stringResource(R.string.pick_a_word) else stringResource(R.string.no_definition, shown),
        style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Serif),
    )
    if (multi) {
        Text(
            stringResource(R.string.pick_a_word_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
    if (r.suggestions.isNotEmpty()) {
        if (!multi) {
            Text(
                stringResource(R.string.did_you_mean),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 12.dp),
        ) {
            r.suggestions.take(16).forEach { w ->
                SuggestionChip(onClick = { actions.onWord(w) }, label = { Text(w) })
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    ActionRow(page, shown, actions)
    r.onlineError?.let { ErrorLine(it) }
}

@Composable
private fun Skeleton() {
    val alpha by rememberInfiniteTransition(label = "skeleton").animateFloat(
        0.35f, 0.9f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "alpha",
    )
    val color = MaterialTheme.colorScheme.surfaceContainerHighest
    @Composable
    fun bar(w: Float, h: Int, top: Int = 0) = Box(
        Modifier
            .padding(top = top.dp)
            .fillMaxWidth(w)
            .height(h.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(color, RoundedCornerShape(8.dp))
    )
    Column {
        bar(0.4f, 40)
        bar(0.25f, 18, 12)
        bar(0.15f, 16, 28)
        bar(1f, 16, 16)
        bar(0.8f, 16, 8)
        bar(0.6f, 14, 12)
        bar(1f, 16, 24)
        bar(0.7f, 16, 8)
        bar(0.5f, 14, 12)
        Spacer(Modifier.height(48.dp))
    }
}

@Composable
private fun EntryView(entry: WordEntry, actions: ResultActions) {
    Column(Modifier.fillMaxWidth()) {
        val speak = actions.onSpeak
        val speakButton: @Composable () -> Unit = {
            if (speak != null) {
                IconButton(onClick = { speak(entry.headword) }) {
                    Icon(
                        Icons.AutoMirrored.Outlined.VolumeUp,
                        stringResource(R.string.speak),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                entry.headword,
                style = MaterialTheme.typography.displaySmall.copy(
                    fontFamily = FontFamily.Serif, fontWeight = FontWeight.Medium, fontSize = 36.sp, lineHeight = 42.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f, fill = false),
            )
            // No pronunciation (Wiktionary, many phrases): the speaker sits beside the headword.
            if (entry.pronunciations.isEmpty()) {
                Spacer(Modifier.width(4.dp))
                speakButton()
            }
        }
        if (entry.pronunciations.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    entry.pronunciations.forEach { p ->
                        Text(
                            buildAnnotatedString {
                                p.variety?.let {
                                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontSize = 11.sp)) { append(it) }
                                    append("  ")
                                }
                                append("/${p.ipa}/")
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                speakButton()
            }
        }
        entry.formOf?.let {
            Text(
                stringResource(R.string.form_of, it, entry.headword),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        entry.groups.forEach { GroupView(it, actions) }
    }
}

@Composable
private fun GroupView(group: PosGroup, actions: ResultActions) {
    var expanded by remember { mutableStateOf(false) }
    val shown = if (expanded) group.senses else group.senses.take(SENSES_SHOWN)
    Text(
        group.partOfSpeech,
        style = MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 18.dp),
    )
    shown.forEachIndexed { i, s -> SenseView(i + 1, s, actions) }
    val hidden = group.senses.size - shown.size
    if (hidden > 0) {
        TextButton(onClick = { expanded = true }) { Text(stringResource(R.string.show_more, hidden)) }
    }
}

@Composable
private fun SenseView(n: Int, s: Sense, actions: ResultActions) {
    Row(Modifier.padding(top = 10.dp)) {
        Text(
            "$n",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(26.dp),
        )
        Column(Modifier.weight(1f)) {
            val labelColor = MaterialTheme.colorScheme.tertiary
            Text(
                buildAnnotatedString {
                    if (s.labels.isNotEmpty()) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = labelColor, fontSize = 14.sp)) {
                            append(s.labels.joinToString(", "))
                        }
                        append("  ")
                    }
                    append(s.definition)
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            s.examples.forEach {
                Text(
                    "“$it”",
                    style = MaterialTheme.typography.bodyMedium.copy(fontStyle = FontStyle.Italic),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            WordList(stringResource(R.string.similar), s.synonyms, actions)
            WordList(stringResource(R.string.opposite), s.antonyms, actions)
        }
    }
}

@Composable
private fun WordList(label: String, words: List<String>, actions: ResultActions) {
    if (words.isEmpty()) return
    val shown = words.take(10)
    // Each word is a 40dp-tall touch target; the negative-free layout keeps the line visually tight.
    FlowRow(Modifier.padding(top = 0.dp), verticalArrangement = Arrangement.Center) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 6.dp).heightIn(min = 40.dp).wrapContentHeight(Alignment.CenterVertically),
        )
        shown.forEachIndexed { i, w ->
            Text(
                if (i < shown.lastIndex) "$w," else w,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { actions.onWord(w) }
                    .heightIn(min = 40.dp)
                    .padding(horizontal = 4.dp)
                    .wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
}
