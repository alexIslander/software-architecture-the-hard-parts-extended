package org.kurron.hard.parts.order.core

import org.kurron.hard.parts.shared.WorkflowStatus
import java.time.Instant
import java.util.UUID

data class TimeTravelWorkflowState(
    val workflowId: UUID,
    val orderId: UUID,
    val correlationId: String,
    val idempotencyKey: String,
    val status: WorkflowStatus,
    val lastError: String?,
    val updatedAt: Instant
)

interface TimeTravelWorkflowStore {
    fun findByWorkflowId(workflowId: UUID): TimeTravelWorkflowState?
    fun findByIdempotencyKey(idempotencyKey: String): TimeTravelWorkflowState?
    fun save(state: TimeTravelWorkflowState): TimeTravelWorkflowState
}
