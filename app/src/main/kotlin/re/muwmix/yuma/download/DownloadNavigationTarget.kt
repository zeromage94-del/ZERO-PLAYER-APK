package re.muwmix.yuma.download

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import re.muwmix.yuma.MainActivity
import re.muwmix.yuma.viewmodels.DownloadLibraryTab
import re.muwmix.yuma.ui.screens.Screens

/**
 * Destino contextual do download mais recente (coleção ou faixa única).
 * Usado pela barra superior de progresso / "Abrir" para voltar exatamente
 * à playlist/álbum sendo baixado ou abrir/tocar a faixa concluída.
 */
sealed interface DownloadDestination {
    val title: String
    val formatLabel: String?

    data class Collection(
        val jobId: String,
        val route: String,
        override val title: String,
        val isAlbum: Boolean = false,
        override val formatLabel: String? = null,
    ) : DownloadDestination

    data class SingleTrack(
        val songId: String,
        override val title: String,
        val artist: String = "",
        val album: String = "",
        val thumbnailUrl: String? = null,
        override val formatLabel: String? = null,
    ) : DownloadDestination
}

/** Rótulo curto exibido na barra superior de download (FLAC, MP3 320 ou YouTube). */
fun PlaylistDownloadFormat.shortBadgeLabel(): String =
    when (this) {
        PlaylistDownloadFormat.FLAC -> "FLAC"
        PlaylistDownloadFormat.MP3_320 -> "MP3 320"
        PlaylistDownloadFormat.YOUTUBE -> "YouTube"
    }

/**
 * Resolve a rota de navegação do app a partir do `jobId` do [PlaylistDownloadCoordinator].
 * Retorna `null` para coleções virtuais sem tela dedicada (ex.: seções soltas da Home),
 * caso em que o fallback natural é a tela de Downloads.
 */
fun resolveDownloadCollectionRoute(jobId: String): String? {
    val trimmed = jobId.trim()
    if (trimmed.isEmpty()) return null
    return when {
        trimmed.startsWith("ytm_playlist:") -> {
            val id = trimmed.removePrefix("ytm_playlist:")
            if (id.isNotBlank()) "online_playlist/$id" else null
        }

        trimmed.startsWith("album:") -> {
            val id = trimmed.removePrefix("album:")
            if (id.isNotBlank()) "album/$id" else null
        }

        trimmed.startsWith("spotify_album:") -> {
            val id = trimmed.removePrefix("spotify_album:")
            if (id.isNotBlank()) "spotify_album/$id" else null
        }

        trimmed.startsWith("spotify_playlist:") -> {
            val id = trimmed.removePrefix("spotify_playlist:")
            if (id.isNotBlank()) "spotify_playlist/$id" else null
        }

        trimmed.startsWith("local_playlist:") -> {
            val id = trimmed.removePrefix("local_playlist:")
            if (id.isNotBlank()) "local_playlist/$id" else null
        }

        trimmed.startsWith("auto_playlist:") -> {
            val id = trimmed.removePrefix("auto_playlist:")
            if (id.isNotBlank()) "auto_playlist/$id" else null
        }

        trimmed.startsWith("top_playlist:") -> {
            val id = trimmed.removePrefix("top_playlist:")
            if (id.isNotBlank()) "top_playlist/$id" else null
        }

        trimmed == "spotify_liked" -> "spotify_liked_songs"

        trimmed.startsWith("songs:artist:") || trimmed.startsWith("songs:artist_top:") -> {
            val id = trimmed.substringAfter(':').substringAfter(':')
            if (id.isNotBlank()) "artist/$id" else null
        }

        trimmed.startsWith("spotify_tracks:") || trimmed.startsWith("spotify_artist_top:") -> null

        ':' !in trimmed -> "spotify_playlist/$trimmed"

        else -> null
    }
}

/**
 * Rastreia em memória o destino do download atual/mais recente (thread-safe).
 */
object DownloadDestinationTracker {
    private val _current = MutableStateFlow<DownloadDestination?>(null)
    val current: StateFlow<DownloadDestination?> = _current.asStateFlow()

    fun recordCollection(
        jobId: String,
        title: String,
        isAlbum: Boolean = jobId.startsWith("album:") || jobId.startsWith("spotify_album:"),
        formatLabel: String? = null,
    ) {
        val route = resolveDownloadCollectionRoute(jobId) ?: "auto_playlist/downloaded"
        _current.value =
            DownloadDestination.Collection(
                jobId = jobId,
                route = route,
                title = title.ifBlank { if (isAlbum) "Álbum" else "Playlist" },
                isAlbum = isAlbum,
                formatLabel = formatLabel,
            )
    }

    fun recordSingleTrack(
        songId: String,
        title: String,
        artist: String = "",
        album: String = "",
        thumbnailUrl: String? = null,
        formatLabel: String? = null,
    ) {
        if (songId.isBlank()) return
        _current.value =
            DownloadDestination.SingleTrack(
                songId = songId,
                title = title,
                artist = artist,
                album = album,
                thumbnailUrl = thumbnailUrl,
                formatLabel = formatLabel,
            )
    }

    fun clear() {
        _current.value = null
    }
}

/**
 * Pedido de troca de aba na tela de Downloads quando ela já está no topo da pilha
 * (`launchSingleTop = true` não recria o ViewModel nem atualiza o `SavedStateHandle`).
 */
data class DownloadLibraryTabRequest(
    val tab: DownloadLibraryTab,
    val seq: Long,
)

object DownloadLibraryTabBus {
    private val _request = MutableStateFlow<DownloadLibraryTabRequest?>(null)
    val request: StateFlow<DownloadLibraryTabRequest?> = _request.asStateFlow()

    @Synchronized
    fun requestTab(tab: DownloadLibraryTab) {
        val nextSeq = (_request.value?.seq ?: 0L) + 1L
        _request.value = DownloadLibraryTabRequest(tab = tab, seq = nextSeq)
    }

    fun consume(seq: Long) {
        if (_request.value?.seq == seq) {
            _request.value = null
        }
    }
}

/** Ação resolvida ao tocar na barra superior de download ou no botão "Abrir". */
sealed interface DownloadPopupClickAction {
    data class Navigate(
        val route: String,
        val downloadsTab: DownloadLibraryTab? = null,
    ) : DownloadPopupClickAction

    data class PlaySingleTrack(
        val track: DownloadDestination.SingleTrack,
    ) : DownloadPopupClickAction
}

/**
 * Decide para onde ir ao tocar na barra de download (em andamento ou "Abrir" ao concluir):
 * - Falhas no resumo → abre Downloads > Em andamento para inspecionar/retentar.
 * - Coleção com tela própria (playlist/álbum) → vai direto para essa playlist/álbum.
 * - Faixa única concluída sem falhas → abre e toca a faixa diretamente no player.
 * - Caso contrário → abre a tela de Downloads na aba apropriada.
 */
fun resolveDownloadPopupAction(
    isActive: Boolean,
    hasFailures: Boolean,
    destination: DownloadDestination?,
): DownloadPopupClickAction {
    if (!isActive && hasFailures) {
        return DownloadPopupClickAction.Navigate(
            route = "auto_playlist/downloaded?tab=progress",
            downloadsTab = DownloadLibraryTab.PROGRESS,
        )
    }

    if (destination is DownloadDestination.Collection && destination.route != "auto_playlist/downloaded") {
        return DownloadPopupClickAction.Navigate(route = destination.route)
    }

    if (!isActive && destination is DownloadDestination.SingleTrack) {
        return DownloadPopupClickAction.PlaySingleTrack(destination)
    }

    return if (isActive) {
        DownloadPopupClickAction.Navigate(
            route = "auto_playlist/downloaded?tab=progress",
            downloadsTab = DownloadLibraryTab.PROGRESS,
        )
    } else {
        DownloadPopupClickAction.Navigate(
            route = "auto_playlist/downloaded",
            downloadsTab = DownloadLibraryTab.DOWNLOADED,
        )
    }
}

private val ROUTE_PLACEHOLDER_REGEX = Regex("\\{([^}]+)\\}")

/**
 * Resolve o padrão de rota do Navigation (`spotify_album/{albumId}`, `auto_playlist/{playlist}?tab={tab}`)
 * para a rota concreta sem query string (`spotify_album/123`, `auto_playlist/downloaded`).
 */
fun resolveConcreteNavRoute(
    routePattern: String?,
    argumentLookup: (String) -> String?,
): String? {
    val base = routePattern?.substringBefore('?')?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    var missingPlaceholder = false
    val resolved =
        ROUTE_PLACEHOLDER_REGEX.replace(base) { match ->
            val key = match.groupValues[1]
            val value = argumentLookup(key)?.trim().orEmpty()
            if (value.isEmpty()) {
                missingPlaceholder = true
                match.value
            } else {
                value
            }
        }
    return if (missingPlaceholder) null else resolved
}

/**
 * Verdadeiro quando o usuário já está exatamente na mesma tela concreta (ignorando query `?tab=...`),
 * evitando que `navController.navigate(route) { launchSingleTop = true }` recrie a própria tela
 * por cima dela mesma durante uma transição ativa.
 */
fun isSameDownloadDestinationRoute(
    currentConcreteRoute: String?,
    targetRoute: String,
): Boolean {
    // A aba Downloads mostra a mesma tela que a rota antiga, usada pelos avisos.
    val currentBase =
        currentConcreteRoute?.substringBefore('?')?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { if (it == Screens.Downloads.route) "auto_playlist/downloaded" else it }
            ?: return false
    val targetBase = targetRoute.substringBefore('?').trim().takeIf { it.isNotEmpty() } ?: return false
    return currentBase == targetBase
}

/**
 * PendingIntent centralizado para abrir a tela de Downloads (aba "Em andamento" ou "Baixados")
 * a partir de qualquer notificação de progresso, conclusão ou falha.
 */
fun createDownloadsPendingIntent(
    context: Context,
    tab: DownloadLibraryTab = DownloadLibraryTab.PROGRESS,
    requestCode: Int = if (tab == DownloadLibraryTab.PROGRESS) 0x5A_D001 else 0x5A_D002,
): PendingIntent {
    val route =
        if (tab == DownloadLibraryTab.PROGRESS) {
            "auto_playlist/downloaded?tab=progress"
        } else {
            "auto_playlist/downloaded?tab=downloaded"
        }
    val intent =
        Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("navigate_to", route)
        }
    return PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
