package re.muwmix.yuma.playback.host

import re.muwmix.yuma.playback.PlayerConnection

import re.muwmix.yuma.playback.MusicService

import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlayerConnectionHolder @Inject constructor() {
    val connection = MutableStateFlow<PlayerConnection?>(null)
}
