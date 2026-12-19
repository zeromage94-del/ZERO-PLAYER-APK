package re.muwmix.yuma.domain.repository

import re.muwmix.yuma.constants.UpdateChannel
import re.muwmix.yuma.models.AppUpdateInfo
import kotlinx.coroutines.flow.Flow

interface UpdateRepository {
    fun checkForUpdates(channel: UpdateChannel): Flow<AppUpdateInfo?>
    fun forceCheckForUpdates(channel: UpdateChannel): Flow<AppUpdateInfo?>
}