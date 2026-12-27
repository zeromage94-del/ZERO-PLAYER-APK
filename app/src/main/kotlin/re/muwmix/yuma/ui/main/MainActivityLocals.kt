package re.muwmix.yuma.ui.main

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.staticCompositionLocalOf
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.download.DownloadUtil
import re.muwmix.yuma.download.DownloadedTracks
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.utils.SyncUtils

const val ACTION_SEARCH = "re.muwmix.yuma.action.SEARCH"
const val ACTION_LIBRARY = "re.muwmix.yuma.action.LIBRARY"

val LocalDatabase = staticCompositionLocalOf<MusicDatabase> { error("No database provided") }
val LocalPlayerConnection =
    staticCompositionLocalOf<PlayerConnection?> { error("No PlayerConnection provided") }
val LocalDownloadUtil = staticCompositionLocalOf<DownloadUtil> { error("No DownloadUtil provided") }

/** O que já está baixado, para o selo nas listas. É um [State] para só as linhas afetadas mudarem. */
val LocalDownloadedTracks = staticCompositionLocalOf<State<DownloadedTracks?>> { mutableStateOf(null) }
val LocalSyncUtils = staticCompositionLocalOf<SyncUtils> { error("No SyncUtils provided") }
val LocalSnackbarHostState = staticCompositionLocalOf<SnackbarHostState?> { null }

/** Abre uma tela a partir de uma folha ou menu, que não recebem o NavController: fecha o que está por cima. */
val LocalOpenRoute = staticCompositionLocalOf<(String) -> Unit> { {} }
