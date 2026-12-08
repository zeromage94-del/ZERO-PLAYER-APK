package moe.rukamori.archivetune.db.entities

import androidx.room.Entity
import androidx.room.Fts4

@Fts4(contentEntity = SongEntity::class)
@Entity(tableName = "song_fts")
data class SongFtsEntity(
    val title: String,
    val albumName: String?,
)
