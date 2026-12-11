package moe.rukamori.archivetune.db.entities

import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.FtsOptions

// unicode61 (remove_diacritics padrão) faz a busca ignorar acentos: "cafe" acha "Café".
@Fts4(contentEntity = SongEntity::class, tokenizer = FtsOptions.TOKENIZER_UNICODE61)
@Entity(tableName = "song_fts")
data class SongFtsEntity(
    val title: String,
    val albumName: String?,
)
