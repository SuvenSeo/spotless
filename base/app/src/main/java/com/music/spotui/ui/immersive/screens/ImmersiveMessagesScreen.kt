package com.music.spotui.ui.immersive.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import app.myspoti.engine.R
import com.music.spotui.data.local.InboxMessage
import com.music.spotui.data.local.MessageKind
import com.music.spotui.data.local.MessageStore
import com.music.spotui.ui.components.FastScrollbar
import com.music.spotui.ui.immersive.Immersive
import com.music.spotui.ui.immersive.components.ImmersiveCover
import com.music.spotui.ui.immersive.components.ImmersiveMessageState
import com.music.spotui.ui.immersive.components.immersiveClickable
import com.music.spotui.ui.immersive.pages.ImmersivePageFrame
import com.music.spotui.ui.immersive.shell.ImmersiveBarAction
import com.music.spotui.ui.immersive.shell.ImmersiveTopBar
import com.music.spotui.ui.immersive.shell.immersiveChromeScroll
import com.music.spotui.ui.immersive.shell.immersiveHazeSource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.music.spotui.ui.immersive.shell.immersiveLargeTitle
import com.music.spotui.ui.immersive.shell.immersiveTopContentPadding
import com.music.spotui.ui.navigation.Routes
import com.music.spotui.ui.screens.messageDay
import com.music.spotui.ui.screens.route

/**
 * Messages in the Immersive look: the same feed as the Classic screen, as Spotify has it — cards
 * on the raised surface under a large title over floating glass, newest first and grouped by the
 * day they arrived. A card says what happened over the artwork and what it is under it; a tap
 * opens it and marks it read, a swipe to the left deletes it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImmersiveMessagesScreen(navController: NavController) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MessageStore.init(context) }
    val messages = MessageStore.all()
    val unread = messages.count { !it.read }
    val listState = rememberLazyListState()
    val title = stringResource(R.string.messages_title)
    val unreadLabel = if (unread > 0) pluralStringResource(R.plurals.messages_unread_count, unread, unread) else null

    ImmersivePageFrame {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(top = immersiveTopContentPadding(), bottom = Immersive.BottomChrome),
            modifier = Modifier.fillMaxSize().immersiveHazeSource().immersiveChromeScroll(),
        ) {
            immersiveLargeTitle(title, subtitle = unreadLabel)
            if (messages.isEmpty()) {
                item(key = "messages:empty") {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            stringResource(R.string.messages_empty_title),
                            style = Immersive.Headline,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(start = Immersive.Gutter, end = Immersive.Gutter, top = 40.dp),
                        )
                        ImmersiveMessageState(
                            message = stringResource(R.string.messages_empty_body),
                            actionLabel = stringResource(R.string.messages_empty_whats_new),
                            onAction = { navController.navigate(Routes.WhatsNew.route) },
                        )
                    }
                }
            } else {
                messages.groupBy { messageDay(it.atMs) }.forEach { (day, list) ->
                    item(key = "day:$day") {
                        Text(
                            phoneDayLabel(day),
                            style = Immersive.Caption.copy(fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.fillMaxWidth().padding(start = Immersive.Gutter, end = Immersive.Gutter, top = 18.dp, bottom = 6.dp),
                        )
                    }
                    items(list, key = { "msg:${it.id}" }) { message ->
                        ImmersiveMessageSwipeCard(message) {
                            MessageStore.markRead(message.id)
                            navController.navigate(message.route())
                        }
                    }
                }
            }
        }
        FastScrollbar(listState, Modifier.align(Alignment.CenterEnd))
        ImmersiveTopBar(
            title = title,
            listState = listState,
            onBack = { navController.navigateUp() },
            actions = {
                // Mark all read only while something is unread: a button that does nothing is noise.
                if (unread > 0) {
                    ImmersiveBarAction(
                        Icons.Filled.DoneAll,
                        contentDescription = stringResource(R.string.messages_mark_all_read),
                        onClick = { MessageStore.markAllRead() },
                    )
                }
                ImmersiveBarAction(
                    Icons.Outlined.NewReleases,
                    contentDescription = stringResource(R.string.whats_new_title),
                    onClick = { navController.navigate(Routes.WhatsNew.route) },
                )
            },
        )
    }
}

/** Today, yesterday, or the date as the phone writes it. */
@Composable
private fun phoneDayLabel(day: java.time.LocalDate): String {
    val today = java.time.LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.recents_today)
        today.minusDays(1) -> stringResource(R.string.recents_yesterday)
        else -> com.music.spotui.ui.components.PhoneDates.day(day)
    }
}

/** A card that deletes its message when swiped to the left, over the red it is heading for. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ImmersiveMessageSwipeCard(message: InboxMessage, onClick: () -> Unit) {
    val dismiss = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
        if (value == SwipeToDismissBoxValue.EndToStart) {
            MessageStore.remove(message.id)
            true
        } else {
            false
        }
    })
    SwipeToDismissBox(
        state = dismiss,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxSize().padding(horizontal = Immersive.Gutter, vertical = 6.dp)
                    .clip(Immersive.Card).background(Immersive.Destructive).padding(end = Immersive.Gutter),
            ) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = stringResource(R.string.messages_delete), tint = Immersive.Text, modifier = Modifier.size(22.dp))
            }
        },
    ) {
        // The swipe is not there for TalkBack: the same delete is in the card's actions.
        val delete = stringResource(R.string.messages_delete)
        Box(Modifier.semantics {
            customActions = listOf(CustomAccessibilityAction(delete) { MessageStore.remove(message.id); true })
        }) { ImmersiveMessageCard(message, onClick) }
    }
}

/** What happened over the artwork, what it is under it: the message as Spotify's Messages has it. */
@Composable
private fun ImmersiveMessageCard(message: InboxMessage, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Immersive.Gutter, vertical = 6.dp)
            // Unread cards sit on the raised surface; a read one steps back, its text with it.
            .clip(Immersive.Card)
            .background(if (message.read) Immersive.Raised.copy(alpha = 0.45f) else Immersive.Raised)
            .immersiveClickable(onClick = onClick, pressedScale = 0.98f)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text(
                message.headline,
                style = Immersive.Headline,
                color = if (message.read) Immersive.TextSecondary else Immersive.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (!message.read) Box(Modifier.padding(start = 10.dp).size(8.dp).clip(CircleShape).background(Immersive.Accent))
        }
        if (message.cover.isBlank()) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth().aspectRatio(1.9f).clip(Immersive.CoverMedium)
                    .background(Immersive.Raised.copy(alpha = 0.9f)),
            ) {
                Icon(
                    if (message.kind == MessageKind.APP_UPDATE) Icons.Rounded.AutoAwesome else Icons.Rounded.NotificationsNone,
                    contentDescription = null,
                    tint = Immersive.Text.copy(alpha = 0.85f),
                    modifier = Modifier.size(44.dp),
                )
            }
        } else {
            ImmersiveCover(
                url = message.cover,
                modifier = Modifier.padding(top = 12.dp).fillMaxWidth().aspectRatio(1f),
                shape = Immersive.CoverMedium,
                border = false,
            )
        }
        if (message.detail.isNotBlank()) {
            Text(
                message.detail,
                style = Immersive.Body,
                color = if (message.read) Immersive.TextSecondary else Immersive.Text,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        Text(com.music.spotui.ui.components.PhoneDates.time(LocalContext.current, message.atMs), style = Immersive.Caption, modifier = Modifier.padding(top = 6.dp))
    }
}
