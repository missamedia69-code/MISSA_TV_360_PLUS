package com.missax.core.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.missax.XApp
import com.missax.core.catalog.XItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Dernière lecture d'un titre (film, série, vidéo, épisode de podcast). */
@Entity(tableName = "history")
data class HistoryEntry(
    /** apiName|url du titre (la série, pas l'épisode). */
    @PrimaryKey val showKey: String,
    /** Le titre (XItem en JSON) pour rouvrir sa fiche. */
    val item: String,
    /** Univers où la lecture a commencé (« Reprendre » de cet univers). */
    val universe: String,
    /** Ce qui se lit : le film ou l'épisode (donnée de l'extension). */
    val dataUrl: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val updatedAt: Long = System.currentTimeMillis(),
    val finished: Boolean = false,
    val audio: Boolean = false,
) {
    val xItem: XItem? get() = runCatching { XItem.fromJson(JSONObject(item)) }.getOrNull()
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** Position dans un film ou un épisode précis (barres de progression, « déjà vu »). */
@Entity(tableName = "progress")
data class ProgressEntry(
    @PrimaryKey val dataKey: String,
    val showKey: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val fraction: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val watched: Boolean get() = fraction >= Library.WATCHED
}

@Entity(tableName = "favorites")
data class FavoriteEntry(
    @PrimaryKey val key: String,
    val item: String,
    val universe: String,
    val addedAt: Long = System.currentTimeMillis(),
) {
    val xItem: XItem? get() = runCatching { XItem.fromJson(JSONObject(item)) }.getOrNull()
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM history ORDER BY updatedAt DESC LIMIT 200")
    fun history(): Flow<List<HistoryEntry>>

    @Query("SELECT * FROM history WHERE showKey = :key")
    suspend fun historyOf(key: String): HistoryEntry?

    @Upsert
    suspend fun upsert(entry: HistoryEntry)

    @Query("DELETE FROM history WHERE showKey = :key")
    suspend fun deleteHistory(key: String)

    @Query("DELETE FROM history")
    suspend fun clearHistory()

    @Query("SELECT * FROM progress WHERE showKey = :showKey")
    fun progressOf(showKey: String): Flow<List<ProgressEntry>>

    @Query("SELECT * FROM progress WHERE dataKey = :dataKey")
    suspend fun progress(dataKey: String): ProgressEntry?

    @Upsert
    suspend fun upsert(entry: ProgressEntry)

    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun favorites(): Flow<List<FavoriteEntry>>

    @Upsert
    suspend fun upsert(entry: FavoriteEntry)

    @Query("DELETE FROM favorites WHERE `key` = :key")
    suspend fun deleteFavorite(key: String)
}

@Database(entities = [HistoryEntry::class, ProgressEntry::class, FavoriteEntry::class], version = 1, exportSchema = false)
abstract class XDatabase : RoomDatabase() {
    abstract fun dao(): LibraryDao
}

/** Bibliothèque de l'utilisateur : historique, reprise, favoris (base locale Room). */
object Library {
    /** Au-delà de 92 % : considéré comme vu. */
    const val WATCHED = 0.92f

    private lateinit var appContext: Context
    private var db: XDatabase? = null
    val dao: LibraryDao get() = db!!.dao()

    private val _history = MutableStateFlow<List<HistoryEntry>>(emptyList())
    private val _favorites = MutableStateFlow<List<FavoriteEntry>>(emptyList())
    private val _favoriteKeys = MutableStateFlow<Set<String>>(emptySet())
    val history: StateFlow<List<HistoryEntry>> = _history.asStateFlow()
    val favorites: StateFlow<List<FavoriteEntry>> = _favorites.asStateFlow()
    val favoriteKeys: StateFlow<Set<String>> = _favoriteKeys.asStateFlow()
    private var watch: Job? = null
    /** Profil dont la base est ouverte. */
    var profile = -1
        private set

    fun init(context: Context, profileId: Int = 0) {
        appContext = context.applicationContext
        open(profileId)
    }

    /** Chaque profil a sa propre base : favoris, historique, reprise (cahier des charges, 11). */
    @Synchronized
    fun open(profileId: Int) {
        if (profileId == profile && db != null) return
        watch?.cancel()
        db?.close()
        profile = profileId
        val name = if (profileId == 0) "missax.db" else "missax_p$profileId.db"
        val base = Room.databaseBuilder(appContext, XDatabase::class.java, name)
            .fallbackToDestructiveMigration(true)
            .build()
        db = base
        _history.value = emptyList(); _favorites.value = emptyList(); _favoriteKeys.value = emptySet()
        watch = XApp.scope.launch {
            launch { base.dao().history().collect { _history.value = it } }
            launch { base.dao().favorites().collect { list -> _favorites.value = list; _favoriteKeys.value = list.map { it.key }.toSet() } }
        }
    }

    /** Base d'un profil supprimé. */
    fun delete(profileId: Int) {
        if (profileId != 0) appContext.deleteDatabase("missax_p$profileId.db")
    }

    fun keyOf(item: XItem) = item.apiName + "|" + item.url
    fun dataKey(apiName: String, data: String) = "$apiName|$data"

    fun progressOf(item: XItem): Flow<List<ProgressEntry>> = dao.progressOf(keyOf(item))

    suspend fun historyOf(item: XItem) = dao.historyOf(keyOf(item))
    suspend fun position(apiName: String, data: String) = dao.progress(dataKey(apiName, data))

    fun remove(entry: HistoryEntry) = XApp.scope.launch { dao.deleteHistory(entry.showKey) }
    fun restore(entry: HistoryEntry) = XApp.scope.launch { dao.upsert(entry) }
    fun clearHistory() = XApp.scope.launch { dao.clearHistory() }

    fun toggleFavorite(item: XItem, universe: String) = XApp.scope.launch {
        val key = keyOf(item)
        if (key in favoriteKeys.value) dao.deleteFavorite(key)
        else dao.upsert(FavoriteEntry(key, item.toJson().toString(), universe))
    }
}
