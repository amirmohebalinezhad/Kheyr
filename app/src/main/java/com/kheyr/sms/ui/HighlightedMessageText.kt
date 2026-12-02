package com.kheyr.sms.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import com.kheyr.sms.KheyrApplication
import com.kheyr.sms.conversation.highlightRanges
import com.kheyr.sms.util.MessageLinkDetector
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Composable
fun HighlightedMessageText(
    text: String,
    highlight: String?,
    modifier: Modifier = Modifier,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    highlightColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
    linksEnabled: Boolean = true,
) {
    val context = LocalContext.current
    val links = remember(text, linksEnabled) { if (linksEnabled) MessageLinkDetector.findAll(text) else emptyList() }
    val highlightRanges = remember(text, highlight) { highlightRanges(text, highlight) }
    var pendingLink by remember(text) { mutableStateOf<HttpUrl?>(null) }
    val textDirection = MessageTextDirection.resolve(text)
    val textStyle = messageReadingStyle().copy(textDirection = textDirection)
    // buildAnnotatedString's builder lambda is not composable, so the theme colors have to be
    // read here, in composition, and captured.
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            textDecoration = TextDecoration.Underline,
        ),
    )
    val highlightStyle = SpanStyle(background = highlightColor)

    if (links.isEmpty() && highlightRanges.isEmpty()) {
        Text(text, modifier = modifier, style = textStyle)
        return
    }

    val annotated = buildAnnotatedString {
        append(text)
        links.forEach { link ->
            val annotation = LinkAnnotation.Url(link.url, linkStyles) {
                val destination = link.url.toHttpUrlOrNull()
                if (destination == null) {
                    showLinkUnavailable(context)
                } else if ((context.applicationContext as KheyrApplication).preferences.reviewMessageLinks) {
                    pendingLink = destination
                } else {
                    openMessageLink(context, destination)
                }
            }
            addLink(annotation, link.start, link.end)
        }
        highlightRanges.forEach { match ->
            addStyle(highlightStyle, match.first, match.last + 1)
        }
    }
    Text(annotated, modifier = modifier, style = textStyle)
    pendingLink?.let { destination ->
        MessageLinkReviewDialog(
            destination = destination,
            onDismiss = { pendingLink = null },
            onOpen = {
                pendingLink = null
                openMessageLink(context, destination)
            },
        )
    }
}
