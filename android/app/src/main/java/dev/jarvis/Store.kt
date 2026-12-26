package dev.jarvis

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import kotlinx.coroutines.flow.Flow

val Context.preferences by preferencesDataStore("preferences")
val saveHistory = booleanPreferencesKey("save")
val reduceMotion = booleanPreferencesKey("still")

@Entity(indices = [Index("thread")])
data class Turn(
    val thread: String, val question: String, val answer: String,
    @PrimaryKey(autoGenerate = true) val id: Long = 0
)

@Dao
interface History {
    @Query("SELECT * FROM Turn WHERE thread = :key ORDER BY id")
    suspend fun open(key: String): List<Turn>

    @Query("SELECT * FROM Turn WHERE id IN (SELECT MIN(id) FROM Turn GROUP BY thread) ORDER BY id DESC")
    fun threads(): Flow<List<Turn>>

    @Insert suspend fun add(turn: Turn)
    @Query("DELETE FROM Turn WHERE thread = :key")
    suspend fun remove(key: String)
    @Query("DELETE FROM Turn") suspend fun clear()
}

@Database(entities = [Turn::class], version = 1, exportSchema = false)
abstract class Journal : RoomDatabase() {
    abstract fun history(): History
}
