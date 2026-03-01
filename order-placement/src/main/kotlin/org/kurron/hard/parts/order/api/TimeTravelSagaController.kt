package org.kurron.hard.parts.order.api

import org.kurron.hard.parts.order.core.TimeTravelSagaService
import org.kurron.hard.parts.order.core.TimeTravelWorkflowState
import org.kurron.hard.parts.shared.PurchaseRequest
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/time-travel")
class TimeTravelSagaController(
    private val service: TimeTravelSagaService
) {

    @PostMapping("/purchase")
    fun purchase(@RequestBody request: PurchaseRequest): TimeTravelWorkflowState = service.purchase(request)

    @PostMapping("/purchase/{workflowId}/resume")
    fun resume(
        @PathVariable workflowId: UUID,
        @RequestBody(required = false) request: PurchaseRequest?
    ): TimeTravelWorkflowState = service.resume(workflowId, request)
}
