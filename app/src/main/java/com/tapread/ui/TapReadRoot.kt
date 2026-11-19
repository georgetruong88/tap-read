package com.tapread.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.tapread.TapReadApp
import com.tapread.AppLog
import android.content.Intent
import com.tapread.playback.ReaderService
import kotlinx.coroutines.launch

@Composable
fun TapReadRoot(nfcAvailable: Boolean) {
    val nav = rememberNavController()
    val ctx = LocalContext.current
    val app = TapReadApp.get(ctx)
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pendingLink by AppEvents.pendingTagLink.collectAsState()

    LaunchedEffect(Unit) {
        AppEvents.events.collect { e ->
            when (e) {
                is AppEvent.OpenReader -> nav.navigate("reader/${e.bookId}") { launchSingleTop = true }
                is AppEvent.LinkTag -> AppEvents.pendingTagLink.value = e.uid
                is AppEvent.OpenScan -> nav.navigate("scan") { launchSingleTop = true }
                is AppEvent.Message -> scope.launch { snack.showSnackbar(e.text) }
                is AppEvent.ImportFile -> scope.launch {
                    snack.showSnackbar("Importing…")
                    runCatching { app.repo.importFile(e.uri) }
                        .onSuccess { b -> ReaderService.play(ctx, b.id); nav.navigate("reader/${b.id}") }
                        .onFailure { snack.showSnackbar("Import failed: ${it.message}") }
                }
            }
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route ?: "library"
    val tabs = listOf(
        Triple("library", "Library", Icons.Filled.LibraryBooks),
        Triple("scan", "Tap / Scan", Icons.Filled.Nfc),
        Triple("voices", "Voices", Icons.Filled.RecordVoiceOver),
        Triple("settings", "Settings", Icons.Filled.Settings),
    )

    Scaffold(
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            NavigationBar {
                tabs.forEach { (r, label, icon) ->
                    NavigationBarItem(
                        selected = route.startsWith(r),
                        onClick = {
                            nav.navigate(r) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true; restoreState = true
                            }
                        },
                        icon = { Icon(icon, label) }, label = { Text(label) },
                    )
                }
            }
        },
    ) { pad ->
        val start = remember { if (app.prefs.value.startOnScan) "scan" else "library" }
        NavHost(nav, startDestination = start, modifier = Modifier.padding(pad)) {
            composable("library") {
                LibraryScreen(
                    openReader = { nav.navigate("reader/$it") },
                    message = { m -> scope.launch { snack.showSnackbar(m) } },
                )
            }
            composable("scan") {
                ScanScreen(nfcAvailable = nfcAvailable, openReader = { nav.navigate("reader/$it") },
                    message = { m -> scope.launch { snack.showSnackbar(m) } })
            }
            composable("reader/{id}") { entry ->
                ReaderScreen(bookId = entry.arguments?.getString("id") ?: "", back = { nav.popBackStack() })
            }
            composable("voices") { VoicesScreen(message = { m -> scope.launch { snack.showSnackbar(m) } }) }
            composable("settings") { SettingsScreen() }
        }
    }

    // Previous run crashed: show what happened so it can be reported.
    val crash by AppLog.lastCrash.collectAsState()
    crash?.let { c ->
        AlertDialog(
            onDismissRequest = { AppLog.lastCrash.value = null },
            title = { Text("TapRead crashed last time") },
            text = { androidx.compose.foundation.lazy.LazyColumn { item { Text(c.take(3000), style = androidx.compose.material3.MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)) } } },
            confirmButton = {
                TextButton(onClick = {
                    ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, c), "Share crash"))
                }) { Text("Share") }
            },
            dismissButton = { TextButton(onClick = { AppLog.lastCrash.value = null }) { Text("Close") } },
        )
    }

    // Unknown NFC sticker was tapped: let the user attach it to a book.
    pendingLink?.let { uid ->
        val books by app.library.books.collectAsState()
        AlertDialog(
            onDismissRequest = { AppEvents.pendingTagLink.value = null },
            title = { Text("New tag on a cover") },
            text = {
                if (books.isEmpty()) Text("Tag $uid isn't linked to anything yet. Import a book first, then use “Link NFC tag” from its menu.")
                else androidx.compose.foundation.lazy.LazyColumn {
                    item { Text("Which book is this tag stuck on? (tag $uid)") }
                    items(books.size) { i ->
                        val b = books[i]
                        TextButton(onClick = {
                            app.library.update(b.id) { it.copy(nfcTagId = uid) }
                            AppEvents.pendingTagLink.value = null
                            ReaderService.play(ctx, b.id)
                            nav.navigate("reader/${b.id}")
                        }) { Text(b.title) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { AppEvents.pendingTagLink.value = null; nav.navigate("scan") }) { Text("Scan cover instead") }
            },
            dismissButton = { TextButton(onClick = { AppEvents.pendingTagLink.value = null }) { Text("Cancel") } },
        )
    }
}
