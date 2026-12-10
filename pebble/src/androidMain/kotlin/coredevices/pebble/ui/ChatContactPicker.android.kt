package coredevices.pebble.ui

import androidx.compose.runtime.Composable

@Composable
actual fun rememberSystemChatContactPicker(onPicked: (name: String, number: String) -> Unit): (() -> Unit)? = null
