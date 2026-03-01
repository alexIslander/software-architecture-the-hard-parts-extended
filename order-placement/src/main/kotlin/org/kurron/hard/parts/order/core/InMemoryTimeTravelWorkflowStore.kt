package org.kurron.hard.parts.order.core

import org.springframework.stereotype.Component
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Component
class InMemoryTimeTravelWorkflowStore : TimeTravelWorkflowStore {

    private val states = ConcurrentHashMap<UUID, TimeTravelWorkflowState>()
    private val byIdempotency = ConcurrentHashMap<String, UUID>()

    override fun findByWorkflowId(workflowId: UUID): TimeTravelWorkflowState? = states[workflowId]

    override fun findByIdempotencyKey(idempotencyKey: String): TimeTravelWorkflowState? {
        val workflowId = byIdempotency[idempotencyKey] ?: return null
        return states[workflowId]
    }

    override fun save(state: TimeTravelWorkflowState): TimeTravelWorkflowState {
        states[state.workflowId] = state
        byIdempotency[state.idempotencyKey] = state.workflowId
        return state
    }
}
