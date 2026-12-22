package re.muwmix.yuma.ui.screens.settings.alarm

import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import re.muwmix.yuma.R
import re.muwmix.yuma.alarm.MusicAlarm
import re.muwmix.yuma.alarm.MusicAlarms
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.ui.component.DefaultDialog
import re.muwmix.yuma.ui.component.PreferenceEntry
import re.muwmix.yuma.ui.component.PreferenceGroup
import re.muwmix.yuma.ui.component.YumaChip
import re.muwmix.yuma.ui.screens.settings.components.YumaSettingsScaffold
import re.muwmix.yuma.ui.utils.backToMain
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class AlarmSource(
    val id: String,
    val name: String,
)

@HiltViewModel
class AlarmSettingsViewModel
    @Inject
    constructor(
        private val musicAlarms: MusicAlarms,
        database: MusicDatabase,
    ) : ViewModel() {
        val alarms: StateFlow<List<MusicAlarm>> = musicAlarms.alarms

        /** Só playlists com músicas guardadas na biblioteca: são as que o despertador consegue abrir sozinho. */
        val playlists: StateFlow<List<AlarmSource>> =
            database
                .playlistsByNameAsc()
                .map { list -> list.filter { it.songCount > 0 }.map { AlarmSource(it.id, it.playlist.name) } }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

        fun save(alarm: MusicAlarm) = musicAlarms.save(alarm)

        fun delete(id: String) = musicAlarms.delete(id)
    }

@Composable
fun AlarmSettings(
    navController: NavController,
    viewModel: AlarmSettingsViewModel = hiltViewModel(),
) {
    val alarms by viewModel.alarms.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<MusicAlarm?>(null) }

    YumaSettingsScaffold(
        title = { Text(stringResource(R.string.alarm_title)) },
        onBackClick = navController::navigateUp,
        onBackLongClick = navController::backToMain,
    ) {
        PreferenceGroup {
            alarms.forEach { alarm ->
                item {
                    PreferenceEntry(
                        title = { Text(alarm.timeText(), style = MaterialTheme.typography.headlineSmall) },
                        description = "${alarm.daysText()} · ${alarm.sourceText()}",
                        icon = { Icon(painterResource(R.drawable.timer), null) },
                        trailingContent = {
                            Switch(
                                checked = alarm.enabled,
                                onCheckedChange = { viewModel.save(alarm.copy(enabled = it)) },
                            )
                        },
                        onClick = { editing = alarm },
                    )
                }
            }
            item {
                PreferenceEntry(
                    title = { Text(stringResource(R.string.alarm_add)) },
                    description = stringResource(R.string.alarm_desc),
                    icon = { Icon(painterResource(R.drawable.add), null) },
                    onClick = { editing = MusicAlarm(id = UUID.randomUUID().toString(), hour = 7, minute = 0) },
                )
            }
        }
    }

    editing?.let { alarm ->
        AlarmEditor(
            alarm = alarm,
            isNew = alarms.none { it.id == alarm.id },
            playlists = playlists,
            onSave = {
                viewModel.save(it)
                editing = null
            },
            onDelete = {
                viewModel.delete(alarm.id)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AlarmEditor(
    alarm: MusicAlarm,
    isNew: Boolean,
    playlists: List<AlarmSource>,
    onSave: (MusicAlarm) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val time = rememberTimePickerState(alarm.hour, alarm.minute, DateFormat.is24HourFormat(LocalContext.current))
    var draft by remember(alarm.id) { mutableStateOf(alarm) }
    var choosingSource by remember { mutableStateOf(false) }

    DefaultDialog(
        onDismiss = onDismiss,
        contentScrollable = true,
        buttons = {
            if (!isNew) {
                TextButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
            }
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
            TextButton(onClick = { onSave(draft.copy(hour = time.hour, minute = time.minute, enabled = true)) }) {
                Text(stringResource(R.string.save))
            }
        },
    ) {
        TimePicker(state = time, modifier = Modifier.align(Alignment.CenterHorizontally))

        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        ) {
            DayOfWeek.entries.forEach { day ->
                YumaChip(
                    label = day.shortName(),
                    selected = day.value in draft.days,
                    onClick = {
                        val isOn = day.value in draft.days
                        draft = draft.copy(days = if (isOn) draft.days - day.value else draft.days + day.value)
                    },
                )
            }
        }

        AlarmRow(
            title = stringResource(R.string.alarm_music),
            value = draft.sourceText(),
            onClick = { choosingSource = !choosingSource },
        )
        if (choosingSource) {
            val fixed = listOf(MusicAlarm.SOURCE_LIKED, MusicAlarm.SOURCE_DOWNLOADED).map { AlarmSource(it, "") }
            (fixed + playlists).forEach { source ->
                val option = draft.copy(sourceId = source.id, sourceName = source.name)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clickable {
                        draft = option
                        choosingSource = false
                    },
                ) {
                    RadioButton(selected = source.id == draft.sourceId, onClick = null, modifier = Modifier.padding(12.dp))
                    Text(option.sourceText(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth().clickable { draft = draft.copy(shuffle = !draft.shuffle) }.padding(vertical = 8.dp),
        ) {
            Text(stringResource(R.string.shuffle), modifier = Modifier.weight(1f))
            Switch(checked = draft.shuffle, onCheckedChange = null)
        }
        Text(
            text = stringResource(R.string.alarm_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AlarmRow(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 8.dp)) {
        Text(title)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun MusicAlarm.timeText(): String {
    val pattern = if (DateFormat.is24HourFormat(LocalContext.current)) "HH:mm" else "h:mm a"
    return LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern(pattern))
}

@Composable
private fun MusicAlarm.daysText(): String =
    when (days.size) {
        0 -> stringResource(R.string.alarm_once)
        7 -> stringResource(R.string.alarm_every_day)
        else -> days.sorted().joinToString(", ") { DayOfWeek.of(it).shortName() }
    }

@Composable
private fun MusicAlarm.sourceText(): String =
    when (sourceId) {
        MusicAlarm.SOURCE_LIKED -> stringResource(R.string.liked_songs)
        MusicAlarm.SOURCE_DOWNLOADED -> stringResource(R.string.alarm_source_downloaded)
        else -> sourceName
    }

private fun DayOfWeek.shortName(): String = getDisplayName(TextStyle.SHORT, Locale.getDefault()).removeSuffix(".")
