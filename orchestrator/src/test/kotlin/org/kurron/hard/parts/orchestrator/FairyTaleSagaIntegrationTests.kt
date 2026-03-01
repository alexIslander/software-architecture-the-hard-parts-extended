package org.kurron.hard.parts.orchestrator

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.kurron.hard.parts.shared.PurchaseRequest
import org.kurron.hard.parts.shared.WorkflowStatus
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class FairyTaleSagaIntegrationTests {

    private lateinit var orderServer: MockWebServer
    private lateinit var paymentServer: MockWebServer
    private lateinit var fulfillmentServer: MockWebServer
    private lateinit var emailServer: MockWebServer
    private lateinit var service: FairyTaleSagaService

    @BeforeEach
    fun setup() {
        orderServer = MockWebServer().apply { start() }
        paymentServer = MockWebServer().apply { start() }
        fulfillmentServer = MockWebServer().apply { start() }
        emailServer = MockWebServer().apply { start() }

        val requestFactory = SimpleClientHttpRequestFactory().apply {
            setConnectTimeout(1_000)
            setReadTimeout(1_000)
        }

        service = FairyTaleSagaService(
            store = FairyTaleInMemoryWorkflowStore(),
            restClient = RestClient.builder().requestFactory(requestFactory).build(),
            properties = OrchestratorProperties(
                orderUrl = orderServer.url("/").toString().removeSuffix("/"),
                paymentUrl = paymentServer.url("/").toString().removeSuffix("/"),
                fulfillmentUrl = fulfillmentServer.url("/").toString().removeSuffix("/"),
                emailUrl = emailServer.url("/").toString().removeSuffix("/"),
                retryMaxAttempts = 2
            )
        )
    }

    @AfterEach
    fun tearDown() {
        orderServer.shutdown()
        paymentServer.shutdown()
        fulfillmentServer.shutdown()
        emailServer.shutdown()
    }

    @Test
    fun `happy path reaches EMAIL_OK`() {
        val orderId = UUID.randomUUID()
        val correlationId = UUID.randomUUID().toString()
        orderServer.enqueue(ok(orderId, correlationId))
        paymentServer.enqueue(ok(orderId, correlationId))
        fulfillmentServer.enqueue(ok(orderId, correlationId))
        emailServer.enqueue(ok(orderId, correlationId))

        val result = service.purchase(
            PurchaseRequest(orderId, "customer@example.com", "SKU-FT-1", BigDecimal.TEN, "fairy-happy")
        )

        assertEquals(WorkflowStatus.EMAIL_OK, result.status)
    }

    @Test
    fun `fulfillment failure does not trigger compensation`() {
        val orderId = UUID.randomUUID()
        val correlationId = UUID.randomUUID().toString()
        orderServer.enqueue(ok(orderId, correlationId))
        paymentServer.enqueue(ok(orderId, correlationId))
        fulfillmentServer.enqueue(failed(orderId, correlationId, "inventory lag"))

        val result = service.purchase(
            PurchaseRequest(orderId, "customer@example.com", "SKU-FT-2", BigDecimal.TEN, "fairy-no-comp")
        )

        assertEquals(WorkflowStatus.FAILED, result.status)
        assertTrue(result.lastError!!.contains("fulfillment failure"))
        assertEquals(1, paymentServer.requestCount)
    }

    @Test
    fun `resume reaches completion after transient fulfillment failure`() {
        val orderId = UUID.randomUUID()
        val correlationId = UUID.randomUUID().toString()
        orderServer.enqueue(ok(orderId, correlationId))
        paymentServer.enqueue(ok(orderId, correlationId))
        fulfillmentServer.enqueue(MockResponse().setResponseCode(500))
        fulfillmentServer.enqueue(MockResponse().setResponseCode(500))

        val first = service.purchase(
            PurchaseRequest(orderId, "customer@example.com", "SKU-FT-3", BigDecimal.TEN, "fairy-resume")
        )
        assertEquals(WorkflowStatus.FAILED, first.status)
        assertEquals(1, paymentServer.requestCount)

        fulfillmentServer.enqueue(ok(orderId, correlationId))
        emailServer.enqueue(ok(orderId, correlationId))

        val resumed = service.resume(
            first.workflowId,
            PurchaseRequest(orderId, "customer@example.com", "SKU-FT-3", BigDecimal.TEN, "fairy-resume")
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

    private class FairyTaleInMemoryWorkflowStore : WorkflowStore {
        private val backing = ConcurrentHashMap<Long, WorkflowState>()
        private var sequence = 0L

        override fun findByWorkflowId(workflowId: UUID): WorkflowState? =
            backing.values.firstOrNull { it.workflowId == workflowId }

        override fun findByIdempotencyKey(idempotencyKey: String): WorkflowState? =
            backing.values.firstOrNull { it.idempotencyKey == idempotencyKey }

        override fun save(state: WorkflowState): WorkflowState {
            val id = state.id ?: ++sequence
            val updated = state.copy(id = id)
            backing[id] = updated
            return updated
        }
    }
}
