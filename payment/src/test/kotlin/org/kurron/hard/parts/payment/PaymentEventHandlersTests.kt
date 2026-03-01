package org.kurron.hard.parts.payment

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.kurron.hard.parts.payment.async.PaymentEventHandlers
import org.kurron.hard.parts.payment.core.PaymentDomainService
import org.kurron.hard.parts.shared.CompensationEvent
import org.kurron.hard.parts.shared.FailureEvent
import org.kurron.hard.parts.shared.FailureStage
import org.kurron.hard.parts.shared.PaymentCommand
import org.kurron.hard.parts.shared.SagaEvent
import org.kurron.hard.parts.shared.SagaTopics
import org.springframework.amqp.rabbit.core.RabbitTemplate
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

class PaymentEventHandlersTests {

    private val rabbitTemplate = CapturingRabbitTemplate()
    private val domainService = PaymentDomainService()
    private val handlers = PaymentEventHandlers(domainService, rabbitTemplate)

    @Test
    fun `order placed publishes payment processed event`() {
        val orderId = UUID.randomUUID()
        handlers.onOrderPlaced(
            SagaEvent(
                eventId = "evt-pay-1",
                correlationId = "corr-1",
                orderId = orderId,
                eventType = SagaTopics.ORDER_PLACED,
                createdAt = Instant.now(),
                payload = mapOf("amount" to BigDecimal.TEN)
            )
        )

        val published = rabbitTemplate.sent.single()
        assertEquals(SagaTopics.EXCHANGE, published.exchange)
        assertEquals(SagaTopics.PAYMENT_PROCESSED, published.routingKey)
        assertEquals("CHARGED", domainService.status(orderId))
    }

    @Test
    fun `email failure publishes compensation completed after refund`() {
        val orderId = UUID.randomUUID()
        domainService.charge(PaymentCommand(orderId, BigDecimal.TEN, "corr-2", "idem-2"))

        handlers.onFailure(
            FailureEvent(
                eventId = "evt-failure-2",
                correlationId = "corr-2",
                orderId = orderId,
                stage = FailureStage.EMAIL,
                reason = "smtp timeout",
                createdAt = Instant.now()
            )
        )

        val published = rabbitTemplate.sent.single()
        assertEquals(SagaTopics.EXCHANGE, published.exchange)
        assertEquals(SagaTopics.COMPENSATION_COMPLETED, published.routingKey)
        val payload = published.message as CompensationEvent
        assertEquals("payment", payload.compensatedBy)
        assertEquals("REFUNDED", domainService.status(orderId))
    }
}

private data class PublishedMessage(
    val exchange: String,
    val routingKey: String,
    val message: Any
)

private class CapturingRabbitTemplate : RabbitTemplate() {
    val sent = mutableListOf<PublishedMessage>()

    override fun convertAndSend(exchange: String, routingKey: String, message: Any) {
        sent.add(PublishedMessage(exchange, routingKey, message))
    }
}
