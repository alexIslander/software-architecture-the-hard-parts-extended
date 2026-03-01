package org.kurron.hard.parts.order

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.kurron.hard.parts.order.config.TimeTravelSagaProperties
import org.kurron.hard.parts.order.core.OrderDomainService
import org.kurron.hard.parts.order.core.TimeTravelSagaService
import org.kurron.hard.parts.order.core.TimeTravelWorkflowStore
import org.kurron.hard.parts.order.core.TimeTravelWorkflowState
import org.kurron.hard.parts.shared.PurchaseRequest
import org.kurron.hard.parts.shared.WorkflowStatus
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class TimeTravelSagaIntegrationTests {

    private lateinit var paymentServer: MockWebServer
    private lateinit var fulfillmentServer: MockWebServer
    private lateinit var emailServer: MockWebServer
    private lateinit var service: TimeTravelSagaService

    @BeforeEach
    fun setup() {
        paymentServer = MockWebServer().apply { start() }
        fulfillmentServer = MockWebServer().apply { start() }
        emailServer = MockWebServer().apply { start() }

        val requestFactory = SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(1_000)
            setReadTimeout(1_000)
        }

        service = TimeTravelSagaService(
            orders = OrderDomainService(),
            store = InMemoryTimeTravelStore(),
            restClient = RestClient.builder().requestFactory(requestFactory).build(),
            properties = TimeTravelSagaProperties(
                paymentUrl = paymentServer.url("/").toString().removeSuffix("/"),
                fulfillmentUrl = fulfillmentServer.url("/").toString().removeSuffix("/"),
                emailUrl = emailServer.url("/").toString().removeSuffix("/"),
                retryMaxAttempts = 2
            )
        )
    }

    @AfterEach
    fun tearDown() {
        paymentServer.shutdown()
        fulfillmentServer.shutdown()
        emailServer.shutdown()
    }

    @Test
    fun `happy path reaches EMAIL_OK`() {
        val orderId = UUID.randomUUID()
        val correlationId = UUID.randomUUID().toString()
        paymentServer.enqueue(ok(orderId, correlationId))
        fulfillmentServer.enqueue(ok(orderId, correlationId))
        emailServer.enqueue(ok(orderId, correlationId))

        val result = service.purchase(
            PurchaseRequest(orderId, "customer@example.com", "SKU-TT-1", BigDecimal.TEN, "tt-happy")
        )

        assertEquals(WorkflowStatus.EMAIL_OK, result.status)
    }

    @Test
    fun `fulfillment failure leaves workflow failed without compensation`() {
        val orderId = UUID.randomUUID()
        val correlationId = UUID.randomUUID().toString()
        paymentServer.enqueue(ok(orderId, correlationId))
        fulfillmentServer.enqueue(failed(orderId, correlationId, "reserve timeout"))

        val result = service.purchase(
            PurchaseRequest(orderId, "customer@example.com", "SKU-TT-2", BigDecimal.TEN, "tt-no-comp")
        )

        assertEquals(WorkflowStatus.FAILED, result.status)
        assertTrue(result.lastError!!.contains("fulfillment failure"))
        assertEquals(1, paymentServer.requestCount)
    }

    @Test
    fun `resume converges after transient fulfillment outage`() {
        val orderId = UUID.randomUUID()
        val correlationId = UUID.randomUUID().toString()
        paymentServer.enqueue(ok(orderId, correlationId))
        fulfillmentServer.enqueue(MockResponse().setResponseCode(500))
        fulfillmentServer.enqueue(MockResponse().setResponseCode(500))

        val first = service.purchase(
            PurchaseRequest(orderId, "customer@example.com", "SKU-TT-3", BigDecimal.TEN, "tt-resume")
        )

        assertEquals(WorkflowStatus.FAILED, first.status)
        assertEquals(1, paymentServer.requestCount)

        fulfillmentServer.enqueue(ok(orderId, correlationId))
        emailServer.enqueue(ok(orderId, correlationId))

        val resumed = service.resume(
            first.workflowId,
            PurchaseRequest(orderId, "customer@example.com", "SKU-TT-3", BigDecimal.TEN, "tt-resume")
        )

        assertEquals(WorkflowStatus.EMAIL_OK, resumed.status)
        assertEquals(1, paymentServer.requestCount)
    }

    private fun ok(orderId: UUID, correlationId: String): MockResponse {
        return MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody("""{"orderId":"$orderId","correlationId":"$correlationId","success":true,"details":"ok"}""")
    }

    private fun failed(orderId: UUID, correlationId: String, details: String): MockResponse {
        return MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody("""{"orderId":"$orderId","correlationId":"$correlationId","success":false,"details":"$details"}""")
    }

    private class InMemoryTimeTravelStore : TimeTravelWorkflowStore {
        private val states = ConcurrentHashMap<UUID, TimeTravelWorkflowState>()
        private val byIdempotency = ConcurrentHashMap<String, UUID>()

        override fun findByWorkflowId(workflowId: UUID): TimeTravelWorkflowState? = states[workflowId]

        override fun findByIdempotencyKey(idempotencyKey: String): TimeTravelWorkflowState? {
            val workflowId = byIdempotency[idempotencyKey] ?: return null
            return states[workflowId]
        }

        override fun save(state: TimeTravelWorkflowState): TimeTravelWorkflowState {
            val updated = state.copy(updatedAt = Instant.now())
            states[updated.workflowId] = updated
            byIdempotency[updated.idempotencyKey] = updated.workflowId
            return updated
        }
    }
}
