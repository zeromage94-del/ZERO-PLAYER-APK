/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.storage

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import org.xmlpull.v1.XmlPullParser
import re.muwmix.yuma.lossless.FlacKvStoreImpl
import java.io.File
import java.io.StringReader

/** Preferência que identifica ou abre uma conta: tokens, cookies, chaves e o e-mail do login. */
internal fun isAccountPreference(name: String): Boolean =
    name in BackupRestoreViewModel.ACCOUNT_PREF_KEYS || name.startsWith(FlacKvStoreImpl.KEY_PREFIX)

/** Existe ao menos uma preferência de conta efetivamente preenchida neste mapa? */
internal fun hasSavedAccountData(preferences: Map<Preferences.Key<*>, Any>): Boolean =
    preferences.any { (key, value) ->
        if (!isAccountPreference(key.name)) return@any false
        when (value) {
            is String -> value.isNotBlank()
            is Set<*> -> value.isNotEmpty()
            is Boolean -> value
            else -> true
        }
    }

/** Determina as categorias reais presentes em um arquivo de backup (O1). */
internal fun detectBackupCategories(
    entryNames: Set<String>,
    settingsEntries: Map<Preferences.Key<*>, Any>?,
    dbPrefix: String,
): Set<BackupCategory> {
    val categories = LinkedHashSet<BackupCategory>()
    if (entryNames.any { it.startsWith(dbPrefix) }) {
        categories.add(BackupCategory.LIBRARY)
    }
    if (settingsEntries != null) {
        if (settingsEntries.keys.any { !isAccountPreference(it.name) }) {
            categories.add(BackupCategory.SETTINGS)
        }
        if (hasSavedAccountData(settingsEntries)) {
            categories.add(BackupCategory.ACCOUNT)
        }
    }
    return categories
}

/** A preferência entra no backup, ou volta dele, com estas categorias marcadas? */
internal fun belongsToBackup(
    name: String,
    categories: Set<BackupCategory>,
): Boolean =
    // A pasta do backup automático só existe neste aparelho, e o acesso a ela não vai junto com o arquivo.
    name !in AutoBackup.PREFERENCE_NAMES &&
        (if (isAccountPreference(name)) BackupCategory.ACCOUNT else BackupCategory.SETTINGS) in categories

/** Lê o `settings.xml` do backup sem gravar nada. */
internal fun parseSettingsXml(content: String): Map<Preferences.Key<*>, Any> {
    if (content.isBlank()) return emptyMap()
    val parser = android.util.Xml.newPullParser()
    runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
    runCatching { parser.setFeature(XmlPullParser.FEATURE_VALIDATION, false) }
    parser.setInput(StringReader(content))

    val restored = LinkedHashMap<Preferences.Key<*>, Any>()
    var eventType = parser.eventType
    while (eventType != XmlPullParser.END_DOCUMENT) {
        val keyName = if (eventType == XmlPullParser.START_TAG) parser.getAttributeValue(null, "name") else null
        if (keyName != null) {
            val value = parser.getAttributeValue(null, "value")
            when (parser.name) {
                "boolean" -> value?.toBoolean()?.let { restored[booleanPreferencesKey(keyName)] = it }
                "int" -> value?.toIntOrNull()?.let { restored[intPreferencesKey(keyName)] = it }
                "long" -> value?.toLongOrNull()?.let { restored[longPreferencesKey(keyName)] = it }
                "float" -> value?.toFloatOrNull()?.let { restored[floatPreferencesKey(keyName)] = it }
                "string" -> value?.let { restored[stringPreferencesKey(keyName)] = it }
                "string-set" -> restored[stringSetPreferencesKey(keyName)] = parser.readItems()
            }
        }
        eventType = parser.next()
    }
    return restored
}

private fun XmlPullParser.readItems(): Set<String> {
    val values = LinkedHashSet<String>()
    while (true) {
        val next = next()
        when {
            next == XmlPullParser.START_TAG && name == "item" -> values.add(nextText())
            next == XmlPullParser.END_TAG && name == "string-set" -> return values
            next == XmlPullParser.END_DOCUMENT -> return values
        }
    }
}

/**
 * Lê o arquivo de preferências dos backups antigos. Copiá-lo por cima do arquivo em uso trocava também as contas
 * de quem não marcou essa parte, e o app ainda aberto podia gravar o estado antigo de volta.
 */
internal suspend fun readPreferencesFile(file: File): Map<Preferences.Key<*>, Any> {
    val job = Job()
    return try {
        PreferenceDataStoreFactory
            .create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
            .data
            .first()
            .asMap()
    } finally {
        job.cancelAndJoin()
    }
}

/** Grava as preferências lidas do backup que pertencem às [categories] marcadas. */
internal fun MutablePreferences.restoreFrom(
    restored: Map<Preferences.Key<*>, Any>,
    categories: Set<BackupCategory>,
) {
    restored.forEach { (key, value) ->
        if (!belongsToBackup(key.name, categories)) return@forEach
        @Suppress("UNCHECKED_CAST")
        set(key as Preferences.Key<Any>, value)
    }
}
