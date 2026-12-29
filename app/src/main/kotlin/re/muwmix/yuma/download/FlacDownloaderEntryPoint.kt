package re.muwmix.yuma.download

import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.flaccore.community.CommunityStreamResolver
import re.muwmix.yuma.localmedia.LocalSongScanner
import re.muwmix.yuma.playback.resolvers.LosslessStreamResolver

@EntryPoint
@InstallIn(SingletonComponent::class)
interface FlacDownloaderEntryPoint {
    fun losslessStreamResolver(): LosslessStreamResolver

    fun communityStreamResolver(): CommunityStreamResolver

    fun database(): MusicDatabase

    fun safDirectoryManager(): SafDirectoryManager

    fun downloadUtil(): DownloadUtil

    fun localSongScanner(): LocalSongScanner

    fun qobuzDownloadLibrary(): QobuzDownloadLibrary
}
