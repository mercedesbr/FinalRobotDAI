package ar.edu.dai.robotmonitor.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "robots")
data class RobotEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sector: String,
    val battery: Int,
    val status: String,
    val updatedAt: Long
)

/**
 * Fila única que registra cuándo fue la última consulta exitosa.
 * Permite distinguir "nunca se obtuvo la flota" de "flota vacía confirmada",
 * incluso después de que el sistema mate el proceso.
 */
@Entity(tableName = "sync_info")
data class SyncInfoEntity(
    @PrimaryKey val id: Int = 0,
    val lastSuccessAt: Long
)

@Dao
abstract class RobotDao {
    @Query("SELECT * FROM robots ORDER BY id")
    abstract fun observarTodos(): Flow<List<RobotEntity>>

    @Query("SELECT lastSuccessAt FROM sync_info WHERE id = 0")
    abstract fun observarUltimaSincronizacion(): Flow<Long?>

    @Query("DELETE FROM robots")
    abstract suspend fun eliminarTodos()

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insertarTodos(robots: List<RobotEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun guardarSincronizacion(info: SyncInfoEntity)

    /**
     * Reemplazo atómico: o se aplica completo (borrado + inserción + marca de sincronización)
     * o no se aplica nada. Nunca queda la flota vacía o a medias por una falla intermedia.
     */
    @Transaction
    open suspend fun reemplazarFlota(robots: List<RobotEntity>, sincronizadoEn: Long) {
        eliminarTodos()
        insertarTodos(robots)
        guardarSincronizacion(SyncInfoEntity(lastSuccessAt = sincronizadoEn))
    }
}

@Database(entities = [RobotEntity::class, SyncInfoEntity::class], version = 1, exportSchema = false)
abstract class RobotDatabase : RoomDatabase() {
    abstract fun robotDao(): RobotDao

    companion object {
        @Volatile private var instance: RobotDatabase? = null
        fun get(context: Context): RobotDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext,
                RobotDatabase::class.java, "robots.db").build().also { instance = it }
        }
    }
}
