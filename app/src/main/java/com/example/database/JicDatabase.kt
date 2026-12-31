package com.example.database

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
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "session_history")
data class SessionHistoryEntity(
    @PrimaryKey val id: String,
    val role: String,
    val peerDeviceCode: String,
    val peerDeviceName: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val durationSeconds: Long,
    val bytesReceived: Long,
    val bytesSent: Long,
    val transportMode: String,
    val status: String
)

@Entity(tableName = "known_devices")
data class KnownDeviceEntity(
    @PrimaryKey val id: String,
    val deviceCode: String,
    val deviceName: String,
    val keyFingerprint: String,
    val isTrusted: Boolean,
    val isBlocked: Boolean,
    val isRevoked: Boolean,
    val totalBytesRx: Long,
    val totalBytesTx: Long,
    val lastConnectedMs: Long
)

@Entity(tableName = "traffic_samples")
data class TrafficSampleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: String,
    val timestampMs: Long,
    val bytesRxDelta: Long,
    val bytesTxDelta: Long
)

@Dao
interface SessionHistoryDao {
    @Query("SELECT * FROM session_history ORDER BY startedAtMs DESC")
    fun observeAll(): Flow<List<SessionHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(record: SessionHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(records: List<SessionHistoryEntity>)

    @Query("DELETE FROM session_history")
    suspend fun clear()
}

@Dao
interface KnownDeviceDao {
    @Query("SELECT * FROM known_devices ORDER BY lastConnectedMs DESC")
    fun observeAll(): Flow<List<KnownDeviceEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(device: KnownDeviceEntity)

    @Query("UPDATE known_devices SET isTrusted = :trusted WHERE id = :deviceId")
    suspend fun setTrusted(deviceId: String, trusted: Boolean)

    @Query("UPDATE known_devices SET isBlocked = :blocked WHERE id = :deviceId")
    suspend fun setBlocked(deviceId: String, blocked: Boolean)

    @Query("UPDATE known_devices SET isRevoked = :revoked WHERE id = :deviceId")
    suspend fun setRevoked(deviceId: String, revoked: Boolean)

    @Query("UPDATE known_devices SET totalBytesRx = totalBytesRx + :rx, totalBytesTx = totalBytesTx + :tx, lastConnectedMs = :nowMs WHERE id = :deviceId")
    suspend fun addTraffic(deviceId: String, rx: Long, tx: Long, nowMs: Long)
}

@Dao
interface TrafficSampleDao {
    @Query("SELECT * FROM traffic_samples ORDER BY timestampMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 60): Flow<List<TrafficSampleEntity>>

    @Query("SELECT COALESCE(SUM(bytesRxDelta), 0) FROM traffic_samples")
    fun observeTotalRx(): Flow<Long>

    @Query("SELECT COALESCE(SUM(bytesTxDelta), 0) FROM traffic_samples")
    fun observeTotalTx(): Flow<Long>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(sample: TrafficSampleEntity)
}

@Database(
    entities = [
        SessionHistoryEntity::class,
        KnownDeviceEntity::class,
        TrafficSampleEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class JicDatabase : RoomDatabase() {
    abstract fun sessionHistoryDao(): SessionHistoryDao
    abstract fun knownDeviceDao(): KnownDeviceDao
    abstract fun trafficSampleDao(): TrafficSampleDao

    companion object {
        @Volatile
        private var INSTANCE: JicDatabase? = null

        fun getInstance(context: Context): JicDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    JicDatabase::class.java,
                    "jic_database"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

class JicLocalRepository(private val db: JicDatabase) {
    val historyFlow: Flow<List<SessionHistoryEntity>> = db.sessionHistoryDao().observeAll()
    val knownDevicesFlow: Flow<List<KnownDeviceEntity>> = db.knownDeviceDao().observeAll()
    val recentTrafficFlow: Flow<List<TrafficSampleEntity>> = db.trafficSampleDao().observeRecent(60)
    val totalRxFlow: Flow<Long> = db.trafficSampleDao().observeTotalRx()
    val totalTxFlow: Flow<Long> = db.trafficSampleDao().observeTotalTx()

    suspend fun saveHistory(record: SessionHistoryEntity) = db.sessionHistoryDao().upsert(record)
    suspend fun saveHistoryBatch(records: List<SessionHistoryEntity>) = db.sessionHistoryDao().upsertAll(records)
    suspend fun saveKnownDevice(device: KnownDeviceEntity) = db.knownDeviceDao().upsert(device)
    suspend fun setDeviceTrusted(id: String, trusted: Boolean) = db.knownDeviceDao().setTrusted(id, trusted)
    suspend fun setDeviceBlocked(id: String, blocked: Boolean) = db.knownDeviceDao().setBlocked(id, blocked)
    suspend fun setDeviceRevoked(id: String, revoked: Boolean) = db.knownDeviceDao().setRevoked(id, revoked)
    suspend fun recordDeviceTraffic(id: String, rx: Long, tx: Long) =
        db.knownDeviceDao().addTraffic(id, rx, tx, System.currentTimeMillis())

    suspend fun recordTrafficSample(sessionId: String, rxDelta: Long, txDelta: Long) {
        if (rxDelta <= 0L && txDelta <= 0L) return
        db.trafficSampleDao().insert(
            TrafficSampleEntity(
                sessionId = sessionId,
                timestampMs = System.currentTimeMillis(),
                bytesRxDelta = rxDelta,
                bytesTxDelta = txDelta
            )
        )
    }
}
