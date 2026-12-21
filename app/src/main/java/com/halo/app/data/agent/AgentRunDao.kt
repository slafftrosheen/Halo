package com.halo.app.data.agent

import androidx.room.*
import com.halo.app.data.routine.RoutineRunEntity
import kotlinx.coroutines.flow.Flow

data class AgentRunWithSteps(
    @Embedded val run: AgentRunEntity,
    @Relation(parentColumn = "id", entityColumn = "runId") val steps: List<AgentStepEntity>,
)

@Dao
interface AgentRunDao {
    @Query("SELECT * FROM agent_runs WHERE parentRunId IS NULL AND state IN ('COMPLETED','FAILED','CANCELLED','INTERRUPTED') AND updatedAt >= :from AND updatedAt < :until ORDER BY updatedAt, id LIMIT :limit")
    suspend fun dayCompletedRoots(from: Long, until: Long, limit: Int): List<AgentRunEntity>
    @Query("SELECT * FROM agent_runs WHERE parentRunId IS NULL ORDER BY updatedAt DESC, id LIMIT :limit")
    suspend fun recentRoots(limit: Int): List<AgentRunEntity>
    @Transaction
    @Query("SELECT * FROM agent_runs WHERE parentRunId = :parent ORDER BY startedAt")
    suspend fun children(parent: String): List<AgentRunWithSteps>
    @Query("SELECT id FROM agent_runs WHERE parentRunId IS NULL AND state IN ('COMPLETED','FAILED','CANCELLED','INTERRUPTED') ORDER BY updatedAt DESC LIMIT 30")
    fun reflectionCandidateIds(): Flow<List<String>>
    @Query("SELECT id FROM agent_runs WHERE interactionId = :interactionId AND parentRunId IS NULL AND state NOT IN ('COMPLETED','FAILED','CANCELLED','INTERRUPTED') ORDER BY updatedAt DESC LIMIT 1")
    suspend fun activeRootForInteraction(interactionId: String): String?
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRun(entity: AgentRunEntity)
    @Update
    suspend fun updateRun(entity: AgentRunEntity): Int
    @Query("SELECT COUNT(*) FROM agent_steps WHERE idempotencyKey = :key")
    suspend fun countDispatchKey(key: String): Int
    @Query("SELECT COUNT(*) FROM agent_steps WHERE idempotencyKey = :key AND type = :type")
    suspend fun countIdempotencyKeyForType(key: String, type: String): Int
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertStep(entity: AgentStepEntity)
    @Transaction
    @Query("SELECT * FROM agent_runs ORDER BY startedAt DESC")
    fun observeRuns(): Flow<List<AgentRunWithSteps>>
    @Transaction
    @Query("SELECT * FROM agent_runs ORDER BY startedAt DESC")
    suspend fun runHistory(): List<AgentRunWithSteps>
    @Transaction
    @Query("SELECT * FROM agent_runs WHERE id = :id")
    suspend fun get(id: String): AgentRunWithSteps?
    @Transaction
    @Query("""SELECT r.* FROM agent_runs r
        WHERE EXISTS (SELECT 1 FROM agent_steps s WHERE s.runId = r.id
            AND s.type IN ('RunPrepared', 'ContinuityBound') AND instr(s.payloadJson, :binding) > 0)
        AND EXISTS (SELECT 1 FROM agent_steps p WHERE p.runId = r.id AND p.type = 'ToolInvocationPrepared'
            AND instr(p.payloadJson, '"halo_native_destination"') > 0 AND instr(p.payloadJson, 'photo_capture') > 0)""")
    suspend fun phonePhotoRuns(binding: String): List<AgentRunWithSteps>
    @Transaction
    @Query("SELECT * FROM agent_runs WHERE state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED', 'INTERRUPTED')")
    suspend fun nonTerminalRuns(): List<AgentRunWithSteps>
    @Transaction
    @Query("SELECT * FROM agent_runs WHERE state NOT IN ('COMPLETED', 'FAILED', 'CANCELLED', 'INTERRUPTED')")
    suspend fun interruptedRuns(): List<AgentRunWithSteps>
    @Query("SELECT * FROM agent_steps WHERE runId = :runId ORDER BY ordinal ASC, createdAt ASC")
    fun observeStepsForRun(runId: String): Flow<List<AgentStepEntity>>

    /** RUNTIME-018: atomic resume claim. Exactly one caller wins. */
    @Query(
        "UPDATE agent_runs SET state = 'EXECUTING', updatedAt = :now " +
            "WHERE id = :id AND state = :expectedState"
    )
    suspend fun claimResume(id: String, expectedState: String, now: Long): Int

    /** RUNTIME-019: locate the latest journaled input request by request id. */
    @Query(
        "SELECT runId FROM agent_steps WHERE type = 'InputRequested' " +
            "AND payloadJson LIKE :requestIdPattern ORDER BY ordinal DESC LIMIT 1"
    )
    suspend fun latestInputRequestedRunId(requestIdPattern: String): String?

    @Query("""SELECT r.id FROM agent_runs r WHERE r.id = :id OR r.interactionId = :id OR r.parentRunId = :id OR r.rootRunId = :id
        OR instr(r.delegatedInputRefs, :id) > 0 OR EXISTS(SELECT 1 FROM personal_episodes e WHERE e.runId = r.id AND e.id = :id)
        OR EXISTS(SELECT 1 FROM agent_steps s WHERE s.runId = r.id
        AND (s.id = :id OR s.interactionId = :id OR instr(s.payloadJson, :id) > 0)) ORDER BY r.id""")
    suspend fun privateHistoryCandidates(id: String): List<String>
    @Query("SELECT EXISTS(SELECT 1 FROM agent_runs WHERE id = :id)")
    suspend fun exists(id: String): Boolean
    @Query("SELECT * FROM routine_runs WHERE agentRunId = :id ORDER BY id")
    suspend fun privateRoutineRunsForAgent(id: String): List<RoutineRunEntity>

    @Query("DELETE FROM agent_steps WHERE runId = :id") suspend fun withdrawPrivateSteps(id: String): Int
    @Query("DELETE FROM agent_runs WHERE id = :id AND state = :reviewedState")
    suspend fun withdrawPrivateRun(id: String, reviewedState: String): Int
}
