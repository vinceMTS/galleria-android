package app.galleria

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.galleria.data.MediaScope
import app.galleria.files.FileJobs
import app.galleria.folder.AllScreen
import app.galleria.folder.FolderGridScreen
import app.galleria.folder.GridViewModel
import app.galleria.trash.RecentlyDeletedScreen
import app.galleria.home.FirstRunScreen
import app.galleria.home.HomeNavigation
import app.galleria.home.HomeScreen
import app.galleria.home.HomeViewModel
import kotlinx.coroutines.launch

/** The screens of the app (D-032: Navigation 3). The viewer will be a layer above the grids. */
sealed interface Screen {
    data object Home : Screen
    data object All : Screen
    data class Folder(val folderKey: String, val name: String) : Screen
    data object Trash : Screen
}

private const val SEP = "\u0000"

private fun Screen.encode(): String = when (this) {
    Screen.Home -> "home"
    Screen.All -> "all"
    Screen.Trash -> "trash"
    is Screen.Folder -> listOf("folder", folderKey, name).joinToString(SEP)
}

private fun decodeScreen(s: String): Screen {
    val parts = s.split(SEP)
    return when (parts[0]) {
        "all" -> Screen.All
        "trash" -> Screen.Trash
        "folder" -> Screen.Folder(parts[1], parts[2])
        else -> Screen.Home
    }
}

/** The back stack survives rotation and the app being killed in the background. */
private val backStackSaver = listSaver<SnapshotStateList<Screen>, String>(
    save = { stack -> stack.map { it.encode() } },
    restore = { saved -> mutableStateListOf<Screen>().apply { addAll(saved.map(::decodeScreen)) } },
)

/** What the app shows once access is granted: first run (D-009), then home and the grids. */
@Composable
fun GalleriaRoot() {
    val container = (LocalContext.current.applicationContext as GalleriaApp).container
    val media = container.media
    val settings = container.settings
    val scope = rememberCoroutineScope()

    // Keep the index in line with MediaStore while the app is visible.
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            media.watchChanges().collect { media.sync() }
        }
    }

    val firstRunDone by settings.firstRunDone.collectAsStateWithLifecycle(initialValue = null)
    when (firstRunDone) {
        null -> Unit
        false -> FirstRunScreen(
            media = media,
            onSkip = { scope.launch { settings.setFirstRunDone() } },
            onConfirm = { choices ->
                scope.launch {
                    media.saveInclusion(choices)
                    settings.setFirstRunDone()
                }
            },
        )
        true -> Box(Modifier.fillMaxSize()) {
            MainNavigation(container)
            JobsLayer(container.jobs)
        }
    }
}

/**
 * What file actions show wherever the user is (D-026): progress of a copy or move, messages with
 * "Undo", and the system dialog Android sometimes needs to confirm a change (D-043).
 */
@Composable
private fun BoxScope.JobsLayer(jobs: FileJobs) {
    val progress by jobs.progress.collectAsStateWithLifecycle()
    val request by jobs.systemRequest.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val undo = stringResource(R.string.undo)

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        jobs.onSystemResult(result.resultCode == Activity.RESULT_OK)
    }
    LaunchedEffect(request) {
        request?.let { launcher.launch(IntentSenderRequest.Builder(it.intent.intentSender).build()) }
    }
    LaunchedEffect(jobs) {
        jobs.messages.collect { message ->
            val result = snackbar.showSnackbar(
                message.text,
                actionLabel = if (message.undo != null) undo else null,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) message.undo?.invoke()
        }
    }

    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(bottom = 72.dp),
    ) {
        progress?.let { p ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                tonalElevation = 6.dp,
                shadowElevation = 4.dp,
                modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${p.text} (${p.done}/${p.total})", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(
                        progress = { if (p.total == 0) 0f else p.done.toFloat() / p.total },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        SnackbarHost(snackbar)
    }
}

@Composable
private fun MainNavigation(container: AppContainer) {
    val context = LocalContext.current
    val backStack = rememberSaveable(saver = backStackSaver) { mutableStateListOf<Screen>(Screen.Home) }
    // Photos and videos open in the viewer (topics 04 and 05), not written yet.
    val openMedia = { _: Any -> Toast.makeText(context, R.string.viewer_not_yet, Toast.LENGTH_SHORT).show() }

    NavDisplay(
        backStack = backStack,
        onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<Screen.Home> {
                val vm = viewModel { HomeViewModel(container.media, container.settings) }
                val state by vm.state.collectAsStateWithLifecycle()
                HomeScreen(
                    state, vm,
                    HomeNavigation(
                        openFolder = { backStack.add(Screen.Folder(it.folderKey, it.folderName)) },
                        openAll = { backStack.add(Screen.All) },
                        openMedia = openMedia,
                        openTrash = { backStack.add(Screen.Trash) },
                    ),
                )
            }
            entry<Screen.All> {
                val vm = viewModel { GridViewModel(container.media, container.settings, container.files, container.jobs, MediaScope.All) }
                AllScreen(vm, onOpen = openMedia)
            }
            entry<Screen.Folder> { screen ->
                val vm = viewModel {
                    GridViewModel(container.media, container.settings, container.files, container.jobs, MediaScope.Folder(screen.folderKey))
                }
                FolderGridScreen(screen.name, vm, onOpen = openMedia)
            }
            entry<Screen.Trash> {
                RecentlyDeletedScreen(container.media, container.jobs)
            }
        },
    )
}
