package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.model.AccessState
import com.example.model.AppearanceMode
import com.example.model.ConfirmationMode
import com.example.model.FeedEvent
import com.example.model.GameThemeId
import com.example.model.MissionStatus
import com.example.model.PlayerMission
import com.example.model.PlayerStatus
import com.example.model.PlayerSummary
import com.example.model.RoomPhase
import com.example.model.TimerOption
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "sus_mission_prefs")

class AppearancePreferences(private val context: Context) {
    private val keyMode = stringPreferencesKey("appearance_mode")

    val appearanceMode: Flow<AppearanceMode> = context.dataStore.data.map { prefs ->
        val raw = prefs[keyMode]
        AppearanceMode.entries.firstOrNull { it.name == raw } ?: AppearanceMode.SYSTEM
    }

    suspend fun setAppearanceMode(mode: AppearanceMode) {
        context.dataStore.edit { prefs ->
            prefs[keyMode] = mode.name
        }
    }
}

@Entity(tableName = "host_room")
data class HostRoomEntity(
    @PrimaryKey val roomCode: String,
    val serviceUuid: String,
    val themeId: String,
    val timerSeconds: Int,
    val confirmationMode: String,
    val showList: Boolean,
    val phase: String,
    val accessState: String,
    val startHostTimeMs: Long?,
    val updatedAtMs: Long
)

@Entity(tableName = "host_players")
data class HostPlayerEntity(
    @PrimaryKey val id: String,
    val roomCode: String,
    val name: String,
    val publicKey: String,
    val sessionToken: String,
    val status: String,
    val points: Int,
    val completions: Int,
    val fails: Int,
    val reactionsReceived: Int,
    val fastestMissionMs: Long?,
    val isHost: Boolean,
    val connected: Boolean
)

@Entity(tableName = "host_events")
data class HostEventEntity(
    @PrimaryKey val id: String,
    val roomCode: String,
    val timestampHostMs: Long,
    val kind: String,
    val actorId: String,
    val actorName: String,
    val message: String,
    val reactionsJson: String
)

@Entity(tableName = "local_missions")
data class LocalMissionEntity(
    @PrimaryKey val id: String,
    val roomCode: String,
    val slot: Int,
    val text: String,
    val targetId: String,
    val targetName: String,
    val status: String,
    val deadlineHostMs: Long?,
    val doneAtHostMs: Long?,
    val elapsedMs: Long?
)

@Entity(tableName = "local_session")
data class LocalSessionEntity(
    @PrimaryKey val id: String = "active",
    val roomCode: String,
    val playerId: String,
    val playerName: String,
    val sessionToken: String,
    val publicKeyBase64: String,
    val privateKeyBase64: String,
    val clockOffsetMs: Long,
    val isHost: Boolean
)

@Dao
interface SusMissionDao {
    @Query("SELECT * FROM host_room ORDER BY updatedAtMs DESC LIMIT 1")
    fun observeLatestHostRoom(): Flow<HostRoomEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHostRoom(room: HostRoomEntity)

    @Query("SELECT * FROM host_players WHERE roomCode = :roomCode")
    fun observeHostPlayers(roomCode: String): Flow<List<HostPlayerEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHostPlayers(players: List<HostPlayerEntity>)

    @Query("SELECT * FROM host_events WHERE roomCode = :roomCode ORDER BY timestampHostMs DESC")
    fun observeHostEvents(roomCode: String): Flow<List<HostEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertHostEvent(event: HostEventEntity)

    @Query("SELECT * FROM local_missions WHERE roomCode = :roomCode ORDER BY slot ASC")
    fun observeLocalMissions(roomCode: String): Flow<List<LocalMissionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocalMissions(missions: List<LocalMissionEntity>)

    @Query("DELETE FROM local_missions WHERE roomCode = :roomCode")
    suspend fun clearLocalMissions(roomCode: String)

    @Query("SELECT * FROM local_session WHERE id = 'active' LIMIT 1")
    fun observeLocalSession(): Flow<LocalSessionEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLocalSession(session: LocalSessionEntity)

    @Query("DELETE FROM local_session")
    suspend fun clearLocalSession()

    @Query("DELETE FROM host_room")
    suspend fun clearHostRooms()

    @Query("DELETE FROM host_players")
    suspend fun clearHostPlayers()

    @Query("DELETE FROM host_events")
    suspend fun clearHostEvents()
}

@Database(
    entities = [
        HostRoomEntity::class,
        HostPlayerEntity::class,
        HostEventEntity::class,
        LocalMissionEntity::class,
        LocalSessionEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class SusMissionDatabase : RoomDatabase() {
    abstract fun susMissionDao(): SusMissionDao

    companion object {
        @Volatile
        private var INSTANCE: SusMissionDatabase? = null

        fun getInstance(context: Context): SusMissionDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    SusMissionDatabase::class.java,
                    "sus_mission.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

class SusMissionRepository(private val dao: SusMissionDao) {
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val mapAdapter = moshi.adapter<Map<String, Int>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Integer::class.javaObjectType)
    )

    suspend fun saveHostState(
        roomCode: String,
        serviceUuid: String,
        themeId: GameThemeId,
        timerOption: TimerOption,
        confirmationMode: ConfirmationMode,
        showList: Boolean,
        phase: RoomPhase,
        accessState: AccessState,
        startHostTimeMs: Long?,
        players: List<PlayerSummary>,
        sessionTokensById: Map<String, String>
    ) {
        dao.upsertHostRoom(
            HostRoomEntity(
                roomCode = roomCode,
                serviceUuid = serviceUuid,
                themeId = themeId.rawId,
                timerSeconds = timerOption.seconds,
                confirmationMode = confirmationMode.name,
                showList = showList,
                phase = phase.name,
                accessState = accessState.name,
                startHostTimeMs = startHostTimeMs,
                updatedAtMs = System.currentTimeMillis()
            )
        )
        dao.upsertHostPlayers(
            players.map { p ->
                HostPlayerEntity(
                    id = p.id,
                    roomCode = roomCode,
                    name = p.name,
                    publicKey = p.publicKey,
                    sessionToken = sessionTokensById[p.id] ?: "",
                    status = p.status.name,
                    points = p.points,
                    completions = p.completions,
                    fails = p.fails,
                    reactionsReceived = p.reactionsReceived,
                    fastestMissionMs = p.fastestMissionMs,
                    isHost = p.isHost,
                    connected = p.connected
                )
            }
        )
    }

    suspend fun saveHostEvent(roomCode: String, event: FeedEvent) {
        dao.upsertHostEvent(
            HostEventEntity(
                id = event.id,
                roomCode = roomCode,
                timestampHostMs = event.timestampHostMs,
                kind = event.kind,
                actorId = event.actorId,
                actorName = event.actorName,
                message = event.message,
                reactionsJson = mapAdapter.toJson(event.reactions)
            )
        )
    }

    suspend fun saveLocalSession(session: LocalSessionEntity) {
        dao.upsertLocalSession(session)
    }

    suspend fun saveLocalMissions(roomCode: String, missions: List<PlayerMission>) {
        dao.clearLocalMissions(roomCode)
        dao.upsertLocalMissions(
            missions.map { m ->
                LocalMissionEntity(
                    id = m.id,
                    roomCode = roomCode,
                    slot = m.slot,
                    text = m.text,
                    targetId = m.targetId,
                    targetName = m.targetName,
                    status = m.status.name,
                    deadlineHostMs = m.deadlineHostMs,
                    doneAtHostMs = m.doneAtHostMs,
                    elapsedMs = m.elapsedMs
                )
            }
        )
    }

    suspend fun clearActiveRoomData() {
        dao.clearHostRooms()
        dao.clearHostPlayers()
        dao.clearHostEvents()
        dao.clearLocalSession()
    }
}
