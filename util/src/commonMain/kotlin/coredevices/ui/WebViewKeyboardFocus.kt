package coredevices.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusTarget
import coredevices.util.Platform
import coredevices.util.isIOS
import org.koin.compose.koinInject

/**
 * For the full-screen root of a screen whose web page has text fields. When the keyboard opens, Compose
 * on iOS pans the app to the last focused element, even one on a previous screen; one that fills the
 * screen needs no panning.
 */
@Composable
fun Modifier.holdFocusForWebView(): Modifier {
    if (!koinInject<Platform>().isIOS) return this
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(focusRequester) { focusRequester.requestFocus() }
    return focusRequester(focusRequester).focusTarget()
}
