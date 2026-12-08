package com.dockit.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.core.content.IntentCompat
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dockit.app.core.OutputStore
import com.dockit.app.core.Prefs
import com.dockit.app.files.FilesScreen
import com.dockit.app.pdf.InputFile
import com.dockit.app.pdf.PdfMakerScreen
import com.dockit.app.pdftools.OrganizeScreen
import com.dockit.app.pdftools.PdfTool
import com.dockit.app.pdftools.PdfToolScreen
import com.dockit.app.pdftools.SignatureScreen
import com.dockit.app.recorder.RecorderScreen
import com.dockit.app.scanner.QrScreen
import com.dockit.app.scanner.ScannerScreen
import com.dockit.app.settings.SettingsScreen
import com.dockit.app.ui.DocKitTheme
import com.dockit.app.ui.HomeScreen
import com.dockit.app.ui.OnboardingScreen
import com.dockit.app.viewer.PdfViewerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Something another app (or the QS tile) asked us to do. */
sealed interface Incoming {
    data class Share(val uris: List<Uri>) : Incoming
    data class View(val uri: Uri) : Incoming
    data object Record : Incoming
}

class MainActivity : AppCompatActivity() {
    private val incoming = mutableStateOf<Incoming?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)
        com.dockit.app.monetize.Ads.start(this)
        setContent {
            DocKitTheme { Root(incoming.value) { incoming.value = null } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        incoming.value = when (intent?.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?.let { Incoming.Share(listOf(it)) }
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?.takeIf { it.isNotEmpty() }?.let { Incoming.Share(it) }
            Intent.ACTION_VIEW -> intent.data?.let { Incoming.View(it) }
            ACTION_RECORD -> Incoming.Record
            else -> null
        } ?: incoming.value
    }

    companion object {
        const val ACTION_RECORD = "com.dockit.app.action.RECORD"
    }
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector, val iconOff: ImageVector)

private val tabs = listOf(
    Tab("home", R.string.nav_home, Icons.Filled.Home, Icons.Outlined.Home),
    Tab("files", R.string.nav_files, Icons.Filled.Folder, Icons.Outlined.Folder),
    Tab("settings", R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
)

private fun enc(path: String) = Uri.encode(path)

@Composable
private fun Root(incoming: Incoming?, onConsumed: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var showIntro by remember { mutableStateOf(!prefs.onboarded) }
    if (showIntro) {
        OnboardingScreen { prefs.onboarded = true; showIntro = false }
    } else {
        App(incoming, onConsumed) { showIntro = true }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun App(incoming: Incoming?, onConsumed: () -> Unit, onShowIntro: () -> Unit) {
    val context = LocalContext.current
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val topLevel = tabs.firstOrNull { it.route == route }
    var shared by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val openPdf: (File) -> Unit = { f -> nav.navigate("viewer?path=${enc(f.absolutePath)}") }

    LaunchedEffect(incoming) {
        when (incoming) {
            is Incoming.Share -> { shared = incoming.uris; nav.navigate("pdf") }
            is Incoming.View -> runCatching {
                val f = withContext(Dispatchers.IO) {
                    val name = InputFile.from(context, incoming.uri).name.let { if (it.endsWith(".pdf", true)) it else "$it.pdf" }
                    val dir = File(context.cacheDir, "opened").apply { mkdirs() }
                    val target = File(dir, name.replace('/', '_'))
                    val tmp = OutputStore.copyToCache(context, incoming.uri)
                    tmp.copyTo(target, overwrite = true); tmp.delete()
                    target
                }
                openPdf(f)
            }
            Incoming.Record -> nav.navigate("record?auto=true")
            null -> {}
        }
        if (incoming != null) onConsumed()
    }

    Scaffold(
        topBar = {
            if (topLevel != null && topLevel.route != "home") CenterAlignedTopAppBar(title = {
                Text(stringResource(topLevel.label), fontWeight = FontWeight.SemiBold)
            })
        },
        bottomBar = {
            if (topLevel != null) androidx.compose.foundation.layout.Column {
                com.dockit.app.monetize.BannerAd()
                NavigationBar {
                tabs.forEach { tab ->
                    val sel = tab.route == route
                    NavigationBarItem(
                        selected = sel,
                        onClick = { nav.switchTab(tab.route) },
                        icon = { Icon(if (sel) tab.icon else tab.iconOff, null) },
                        label = { Text(stringResource(tab.label)) },
                    )
                }
                }
            }
        },
    ) { pad ->
        NavHost(
            nav, startDestination = "home",
            enterTransition = { slideInHorizontally { it / 5 } + fadeIn() },
            exitTransition = { fadeOut() },
            popEnterTransition = { fadeIn() },
            popExitTransition = { slideOutHorizontally { it / 5 } + fadeOut() },
        ) {
            composable("home", enterTransition = { fadeIn() }, exitTransition = { fadeOut() }) {
                HomeScreen(
                    Modifier.padding(pad),
                    onNavigate = { nav.navigate(it) },
                    onOpenFile = { f -> if (OutputStore.kindOf(f) == OutputStore.Kind.PDF) openPdf(f) else com.dockit.app.core.Share.open(context, f) },
                    onSeeAll = { nav.switchTab("files") },
                )
            }
            composable("files", enterTransition = { fadeIn() }, exitTransition = { fadeOut() }) { FilesScreen(Modifier.padding(pad), openPdf) }
            composable("settings", enterTransition = { fadeIn() }, exitTransition = { fadeOut() }) { SettingsScreen(Modifier.padding(pad), onShowIntro) }

            composable("pdf") {
                val initial = remember { shared }
                LaunchedEffect(Unit) { shared = emptyList() }
                PdfMakerScreen(initial, onBack = { nav.popBackStack() }, onOpenPdf = openPdf)
            }
            composable("scan") { ScannerScreen(onBack = { nav.popBackStack() }, onOpenPdf = openPdf) }
            composable("qr") { QrScreen { nav.popBackStack() } }
            composable("record?auto={auto}", arguments = listOf(navArgument("auto") { type = NavType.BoolType; defaultValue = false })) { e ->
                RecorderScreen(autoStart = e.arguments?.getBoolean("auto") == true) { nav.popBackStack() }
            }
            composable("tool/{name}?path={path}", arguments = listOf(
                navArgument("name") { type = NavType.StringType },
                navArgument("path") { type = NavType.StringType; nullable = true; defaultValue = null },
            )) { e ->
                val tool = runCatching { PdfTool.valueOf(e.arguments?.getString("name")!!) }.getOrDefault(PdfTool.MERGE)
                PdfToolScreen(tool, e.arguments?.getString("path"), { nav.popBackStack() }, openPdf)
            }
            composable("organize?path={path}", arguments = listOf(navArgument("path") { type = NavType.StringType; nullable = true; defaultValue = null })) { e ->
                OrganizeScreen(e.arguments?.getString("path"), { nav.popBackStack() }, openPdf)
            }
            composable("sign?path={path}", arguments = listOf(navArgument("path") { type = NavType.StringType; nullable = true; defaultValue = null })) { e ->
                SignatureScreen(e.arguments?.getString("path"), { nav.popBackStack() }, openPdf)
            }
            composable("viewer?path={path}", arguments = listOf(navArgument("path") { type = NavType.StringType; defaultValue = "" })) { e ->
                PdfViewerScreen(e.arguments?.getString("path").orEmpty()) { nav.popBackStack() }
            }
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
