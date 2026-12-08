package com.dockit.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.core.content.IntentCompat
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.dockit.app.files.FilesScreen
import com.dockit.app.pdf.PdfMakerScreen
import com.dockit.app.recorder.RecorderScreen
import com.dockit.app.scanner.ScannerScreen
import com.dockit.app.settings.SettingsScreen
import com.dockit.app.ui.DocKitTheme
import com.dockit.app.ui.HomeScreen

class MainActivity : ComponentActivity() {
    /** Files shared to DocKit from other apps; consumed by the PDF Maker. */
    private val sharedUris = mutableStateOf<List<Uri>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent {
            DocKitTheme { App(sharedUris.value) { sharedUris.value = emptyList() } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uris = when (intent?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        if (uris.isNotEmpty()) sharedUris.value = uris
    }
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", R.string.nav_home, Icons.Default.Home),
    Tab("files", R.string.nav_files, Icons.Default.Folder),
    Tab("settings", R.string.nav_settings, Icons.Default.Settings),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(sharedUris: List<Uri>, onSharedConsumed: () -> Unit) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val topLevel = tabs.firstOrNull { it.route == route }

    LaunchedEffect(sharedUris) { if (sharedUris.isNotEmpty()) nav.navigate("pdf/false") }

    Scaffold(
        topBar = { if (topLevel != null) TopAppBar(title = { Text(stringResource(if (topLevel.route == "home") R.string.app_name else topLevel.label)) }) },
        bottomBar = {
            if (topLevel != null) NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = tab.route == route,
                        onClick = { nav.switchTab(tab.route) },
                        icon = { Icon(tab.icon, null) },
                        label = { Text(stringResource(tab.label)) },
                    )
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "home") {
            composable("home") {
                HomeScreen(
                    Modifier.padding(pad),
                    onPdf = { nav.navigate("pdf/false") },
                    onScan = { nav.navigate("scan") },
                    onRecord = { nav.navigate("record") },
                    onMerge = { nav.navigate("pdf/true") },
                )
            }
            composable("files") { FilesScreen(Modifier.padding(pad)) }
            composable("settings") { SettingsScreen(Modifier.padding(pad)) }
            composable("pdf/{merge}") { entry ->
                val merge = entry.arguments?.getString("merge") == "true"
                val initial = if (merge) emptyList() else sharedUris
                LaunchedEffect(Unit) { if (initial.isNotEmpty()) onSharedConsumed() }
                PdfMakerScreen(merge, initial) { nav.popBackStack() }
            }
            composable("scan") { ScannerScreen { nav.popBackStack() } }
            composable("record") { RecorderScreen { nav.popBackStack() } }
        }
    }
}

private fun NavHostController.switchTab(route: String) {
    navigate(route) {
        popUpTo("home") { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
