package coredevices.pebble.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.filter
import androidx.paging.map
import androidx.paging.compose.itemKey
import coreapp.pebble.generated.resources.Res
import coreapp.pebble.generated.resources.canned_replies_reorder
import coreapp.pebble.generated.resources.chat_add_contact
import coreapp.pebble.generated.resources.chat_add_selected
import coreapp.pebble.generated.resources.chat_favourites
import coreapp.pebble.generated.resources.chat_favourites_empty
import coreapp.util.generated.resources.Res as UtilRes
import coreapp.util.generated.resources.remove
import coredevices.pebble.rememberLibPebble
import io.rebble.libpebblecommon.chat.ChatPhoneNumber
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** The OS's own contact picker, returning a name and phone number; null where we list contacts ourselves. */
@Composable
expect fun rememberSystemChatContactPicker(onPicked: (name: String, number: String) -> Unit): (() -> Unit)?

@Composable
fun ChatContactsScreen(nav: NavBarNav, topBarParams: TopBarParams) {
    LaunchedEffect(Unit) {
        topBarParams.searchAvailable(null)
        topBarParams.actions {}
        topBarParams.title(getString(Res.string.chat_favourites))
    }
    val libPebble = rememberLibPebble()
    val favourites by libPebble.chatFavourites.collectAsState(initial = emptyList())
    // Local copy so a drag doesn't wait for the database.
    val ordered = remember(favourites) { mutableStateListOf(*favourites.toTypedArray()) }
    val pickSystemContact = rememberSystemChatContactPicker { name, number -> libPebble.addChatFavourite(name, number) }
    val hapticFeedback = LocalHapticFeedback.current
    val lazyListState = rememberLazyListState()
    val reorderableState = rememberReorderableLazyListState(lazyListState) { from, to ->
        val fromIdx = from.index - 1
        val toIdx = to.index - 1
        if (fromIdx in ordered.indices && toIdx in ordered.indices) {
            ordered.add(toIdx, ordered.removeAt(fromIdx))
            hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "header") {
                if (ordered.isEmpty()) {
                    Text(
                        text = stringResource(Res.string.chat_favourites_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
            items(ordered, key = { it.id.toString() }) { contact ->
                ReorderableItem(reorderableState, key = contact.id.toString()) {
                    ListItem(
                        leadingContent = {
                            IconButton(
                                onClick = {},
                                modifier = Modifier.draggableHandle(
                                    onDragStarted = {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                    },
                                    onDragStopped = {
                                        hapticFeedback.performHapticFeedback(HapticFeedbackType.GestureEnd)
                                        libPebble.reorderChatFavourites(ordered.map { it.id })
                                    },
                                ),
                            ) {
                                Icon(Icons.Default.DragHandle, contentDescription = stringResource(Res.string.canned_replies_reorder))
                            }
                        },
                        headlineContent = { Text(contact.name) },
                        supportingContent = { Text(contact.number) },
                        trailingContent = {
                            IconButton(onClick = { libPebble.removeChatFavourite(contact.id) }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(UtilRes.string.remove))
                            }
                        },
                    )
                }
            }
        }
        Button(
            onClick = { pickSystemContact?.invoke() ?: nav.navigateTo(PebbleNavBarRoutes.ChatAddContactRoute) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Text(stringResource(Res.string.chat_add_contact), modifier = Modifier.padding(start = 4.dp))
        }
    }
}

/** Picks from the contacts we sync from the phone (Android). */
@Composable
fun ChatAddContactScreen(nav: NavBarNav, topBarParams: TopBarParams) {
    val libPebble = rememberLibPebble()
    val searchState = remember { SearchState() }
    LaunchedEffect(Unit) {
        topBarParams.searchAvailable(searchState)
        topBarParams.actions {}
        topBarParams.title(getString(Res.string.chat_add_contact))
    }
    val contacts = remember(searchState.query) {
        Pager(
            config = PagingConfig(pageSize = 20, enablePlaceholders = false),
            pagingSourceFactory = {
                libPebble.getContactsWithCounts(searchState.query, onlyNotified = false, onlyWithPhoneNumber = true)
            },
        ).flow.map { page ->
            page.map { ContactNumbers(it.contact.name, it.contact.lookupKey, libPebble.chatPhoneNumbers(it.contact.lookupKey)) }
                .filter { it.numbers.isNotEmpty() }
        }
    }.collectAsLazyPagingItems()
    val favourites by libPebble.chatFavourites.collectAsState(initial = emptyList())
    val favouriteNumbers = remember(favourites) { favourites.map { normalised(it.number) }.toSet() }
    // Number -> name, in the order picked.
    val selected = remember { mutableStateMapOf<String, String>() }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(count = contacts.itemCount, key = contacts.itemKey { it.lookupKey }) { index ->
                val contact = contacts[index] ?: return@items
                Column {
                    contact.numbers.forEach { number ->
                        val alreadyAdded = normalised(number.number) in favouriteNumbers
                        val checked = alreadyAdded || number.number in selected
                        ListItem(
                            leadingContent = { Checkbox(checked = checked, onCheckedChange = null, enabled = !alreadyAdded) },
                            headlineContent = { Text(contact.name) },
                            supportingContent = { Text(listOfNotNull(number.number, number.label).joinToString(" · ")) },
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !alreadyAdded) {
                                if (selected.remove(number.number) == null) selected[number.number] = contact.name
                            },
                        )
                    }
                }
            }
        }
        Button(
            onClick = {
                selected.forEach { (number, name) -> libPebble.addChatFavourite(name, number) }
                nav.goBack()
            },
            enabled = selected.isNotEmpty(),
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Text(stringResource(Res.string.chat_add_selected, selected.size))
        }
    }
}

private class ContactNumbers(val name: String, val lookupKey: String, val numbers: List<ChatPhoneNumber>)

private fun normalised(number: String) = number.filter { it.isDigit() || it == '+' }
