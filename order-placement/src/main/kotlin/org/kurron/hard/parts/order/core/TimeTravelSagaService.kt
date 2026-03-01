package org.kurron.hard.parts.order.core

import org.kurron.hard.parts.order.config.TimeTravelSagaProperties
import org.kurron.hard.parts.shared.EmailCommand
import org.kurron.hard.parts.shared.FailureStage
import org.kurron.hard.parts.shared.FulfillmentCommand
import org.kurron.hard.parts.shared.OrderRecord
import org.kurron.hard.parts.shared.PaymentCommand
import org.kurron.hard.parts.shared.PurchaseRequest
import org.kurron.hard.parts.shared.ServiceResult
import org.kurron.hard.parts.shared.WorkflowStatus
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.time.Instant
import java.util.UUID

@Service
class TimeTravelSagaService(
    private val orders: OrderDomainService,
    private val store: TimeTravelWorkflowStore,
    private val restClient: RestClient,
    private val properties: TimeTravelSagaProperties
) {

    fun purchase(request: PurchaseRequest): TimeTravelWorkflowState {
        val existing = store.findByIdempotencyKey(request.idempotencyKey)
        if (existing != null && existing.status != WorkflowStatus.FAILED) {
            return existing
        }
        val state = existing ?: store.save(
            TimeTravelWorkflowState(
                workflowId = UUID.randomUUID(),
                orderId = request.orderId,
                correlationId = UUID.randomUUID().toString(),
                idempotencyKey = request.idempotencyKey,
                status = WorkflowStatus.STARTED,
                lastError = null,
                updatedAt = Instant.now()
            )
        )
        return continueFromState(state, request)
    }

    fun resume(workflowId: UUID, request: PurchaseRequest?): TimeTravelWorkflowState {
        val state = store.findByWorkflowId(workflowId) ?: error("unknown workflowId: $workflowId")
        val resumableState = if (state.status == WorkflowStatus.FAILED && state.lastError?.contains("|") == true) {
            val previous = state.lastError.substringBefore("|")
            update(state, WorkflowStatus.valueOf(previous), state.lastError.substringAfter("|"))
        } else {
            state
        }
        return continueFromState(resumableState, request)
    }

    private fun continueFromState(existing: TimeTravelWorkflowState, request: PurchaseRequest?): TimeTravelWorkflowState {
        var state = existing
        val purchase = request ?: PurchaseRequest(
            orderId = state.orderId,
            customerEmail = "recovered@example.com",
            itemSku = "UNKNOWN",
            amount = java.math.BigDecimal.ZERO,
            idempotencyKey = state.idempotencyKey
        )

        try {
            if (state.status == WorkflowStatus.STARTED) {
                orders.create(
                    OrderRecord(
                        orderId = purchase.orderId,
                        customerEmail = purchase.customerEmail,
                        itemSku = purchase.itemSku,
                        amount = purchase.amount,
                        status = "PLACED",
                        correlationId = state.correlationId
                    )
                )
                state = update(state, WorkflowStatus.ORDER_OK)
            }

            if (state.status == WorkflowStatus.ORDER_OK) {
                val paymentResult = postWithRetry(
                    "${properties.paymentUrl}/internal/payments/charge",
                    PaymentCommand(
                        orderId = purchase.orderId,
                        amount = purchase.amount,
                        correlationId = state.correlationId,
                        idempotencyKey = state.idempotencyKey,
                        failRequest = purchase.failAtStage == FailureStage.PAYMENT
                    )
                )
                if (!paymentResult.success) {
                    return fail(state, "payment failure: ${paymentResult.details}")
                }
                orders.markStatus(purchase.orderId, "PAYMENT_OK")
                state = update(state, WorkflowStatus.PAYMENT_OK)
            }

            if (state.status == WorkflowStatus.PAYMENT_OK) {
                val fulfillmentResult = postWithRetry(
                    "${properties.fulfillmentUrl}/internal/fulfillment/reserve",
                    FulfillmentCommand(
                        orderId = purchase.orderId,
                        itemSku = purchase.itemSku,
                        correlationId = state.correlationId,
                        idempotencyKey = state.idempotencyKey,
                        failRequest = purchase.failAtStage == FailureStage.FULFILLMENT
                    )
                )
                if (!fulfillmentResult.success) {
                    return fail(state, "fulfillment failure: ${fulfillmentResult.details}")
                }
                orders.markStatus(purchase.orderId, "FULFILLMENT_OK")
                state = update(state, WorkflowStatus.FULFILLMENT_OK)
            }

            if (state.status == WorkflowStatus.FULFILLMENT_OK) {
                val emailResult = postWithRetry(
                    "${properties.emailUrl}/internal/email/send",
                    EmailCommand(
                        orderId = purchase.orderId,
                        customerEmail = purchase.customerEmail,
                        correlationId = state.correlationId,
                        idempotencyKey = state.idempotencyKey,
                        failRequest = purchase.failAtStage == FailureStage.EMAIL
                    )
                )
                if (!emailResult.success) {
                    return fail(state, "email failure: ${emailResult.details}")
                }
                orders.markStatus(purchase.orderId, "EMAIL_OK")
                state = update(state, WorkflowStatus.EMAIL_OK)
            }

            return state
        } catch (ex: Exception) {
            return fail(state, ex.message ?: "unknown time-travel failure")
        }
    }

    private fun update(
        state: TimeTravelWorkflowState,
        status: WorkflowStatus,
        error: String? = null
    ): TimeTravelWorkflowState {
        return store.save(state.copy(status = status, lastError = error, updatedAt = Instant.now()))
    }

    private fun fail(state: TimeTravelWorkflowState, message: String): TimeTravelWorkflowState {
        return update(state, WorkflowStatus.FAILED, "${state.status}|$message")
    }

    private inline fun <reified TRequest : Any> postWithRetry(url: String, body: TRequest): ServiceResult {
        var lastException: Exception? = null
        repeat(properties.retryMaxAttempts) {
            try {
                val response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(ServiceResult::class.java)
                if (response != null) {
                    return response
                }
                return ServiceResult(extractOrderId(body), "", false, "empty response")
            } catch (ex: RestClientException) {
                lastException = ex
            }
        }
        throw lastException ?: IllegalStateException("retry failed for $url")
    }

    private fun extractOrderId(body: Any): UUID {
        return when (body) {
            is PaymentCommand -> body.orderId
            is FulfillmentCommand -> body.orderId
            is EmailCommand -> body.orderId
            else -> UUID.randomUUID()
        }
    }
}
