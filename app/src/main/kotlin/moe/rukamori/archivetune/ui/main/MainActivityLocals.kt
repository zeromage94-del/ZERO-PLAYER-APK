package moe.rukamori.archivetune.ui.main

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.staticCompositionLocalOf
import moe.rukamori.archivetune.db.MusicDatabase
import moe.rukamori.archivetune.download.DownloadUtil
import moe.rukamori.archivetune.download.DownloadedTracks
import moe.rukamori.archivetune.playback.PlayerConnection
import moe.rukamori.archivetune.utils.SyncUtils

const val ACTION_SEARCH = "moe.rukamori.archivetune.action.SEARCH"
const val ACTION_LIBRARY = "moe.rukamori.archivetune.action.LIBRARY"

val LocalDatabase = staticCompositionLocalOf<MusicDatabase> { error("No database provided") }
val LocalPlayerConnection =
    staticCompositionLocalOf<PlayerConnection?> { error("No PlayerConnection provided") }
val LocalDownloadUtil = staticCompositionLocalOf<DownloadUtil> { error("No DownloadUtil provided") }

/** O que já está baixado, para o selo nas listas. É um [State] para só as linhas afetadas mudarem. */
val LocalDownloadedTracks = staticCompositionLocalOf<State<DownloadedTracks?>> { mutableStateOf(null) }
val LocalSyncUtils = staticCompositionLocalOf<SyncUtils> { error("No SyncUtils provided") }
val LocalSnackbarHostState = staticCompositionLocalOf<SnackbarHostState?> { null }
