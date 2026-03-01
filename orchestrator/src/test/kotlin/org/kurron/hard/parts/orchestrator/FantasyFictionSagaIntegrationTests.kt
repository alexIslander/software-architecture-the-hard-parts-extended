package org.kurron.hard.parts.orchestrator

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.kurron.hard.parts.shared.PurchaseRequest
import org.kurron.hard.parts.shared.WorkflowStatus
import org.springframework.http.client.SimpleClientHttpRequestFactory
import org.springframework.web.client.RestClient
import java.math.BigDecimal
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class FantasyFictionSagaIntegrationTests {

    private lateinit var orderServer: MockWebServer
    private lateinit var paymentServer: MockWebServer
    private lateinit var fulfillmentServer: MockWebServer
    private lateinit var emailServer: MockWebServer
    private lateinit var service: FantasyFictionSagaService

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

        service = FantasyFictionSagaService(
            store = InMemoryFantasyStore(),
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
    fun `asynchronous progression reaches EMAIL_OK across advance calls`() {
        val orderId = UUID.randomUUID()
        val correlationId = UUID.randomUUID().toString()
        orderServer.enqueue(ok(orderId, correlationId))
        paymentServer.enqueue(ok(orderId, correlationId))
        fulfillmentServer.enqueue(ok(orderId, correlationId))
        emailServer.enqueue(ok(orderId, correlationId))

        val request = PurchaseRequest(orderId, "customer@example.com", "SKU-FF-1", BigDecimal.TEN, "ff-happy")
        val started = service.purchase(request)
        assertEquals(WorkflowStatus.STARTED, started.status)

        val step1 = service.advance(started.workflowId, request)
        assertEquals(WorkflowStatus.ORDER_OK, step1.status)
        val step2 = service.advance(started.workflowId, request)
        assertEquals(WorkflowStatus.PAYMENT_OK, step2.status)
        val step3 = service.advance(started.workflowId, request)
        assertEquals(WorkflowStatus.FULFILLMENT_OK, step3.status)
        val step4 = service.advance(started.workflowId, request)
        assertEquals(WorkflowStatus.EMAIL_OK, step4.status)
    }

    @Test
    fun `fulfillment failure compensates payment for atomic outcome`() {
        val orderId = UUID.randomUUID()
        val correlationId = UUID.randomUUID().toString()
        orderServer.enqueue(ok(orderId, correlationId))
        paymentServer.enqueue(ok(orderId, correlationId))
        fulfillmentServer.enqueue(failed(orderId, correlationId, "no stock"))
        paymentServer.enqueue(ok(orderId, correlationId))

        val request = PurchaseRequest(orderId, "customer@example.com", "SKU-FF-2", BigDecimal.TEN, "ff-comp")
        val started = service.purchase(request)
        service.advance(started.workflowId, request)
        service.advance(started.workflowId, request)
        val failed = service.advance(started.workflowId, request)

        assertEquals(WorkflowStatus.COMPENSATED, failed.status)
        assertEquals(2, paymentServer.requestCount)
    }

    @Test
    fun `resume continues failed stage after transient outage`() {
        val orderId = UUID.randomUUID()
        val correlationId = UUID.randomUUID().toString()
        orderServer.enqueue(ok(orderId, correlationId))
        paymentServer.enqueue(MockResponse().setResponseCode(500))
        paymentServer.enqueue(MockResponse().setResponseCode(500))

        val request = PurchaseRequest(orderId, "customer@example.com", "SKU-FF-3", BigDecimal.TEN, "ff-resume")
        val started = service.purchase(request)
        val step1 = service.advance(started.workflowId, request)
        assertEquals(WorkflowStatus.ORDER_OK, step1.status)
        val failed = service.advance(started.workflowId, request)
        assertEquals(WorkflowStatus.FAILED, failed.status)

        paymentServer.enqueue(ok(orderId, correlationId))
        fulfillmentServer.enqueue(ok(orderId, correlationId))
        emailServer.enqueue(ok(orderId, correlationId))

        val resumed = service.advance(started.workflowId, request)
        assertEquals(WorkflowStatus.PAYMENT_OK, resumed.status)
        assertEquals(WorkflowStatus.FULFILLMENT_OK, service.advance(started.workflowId, request).status)
        assertEquals(WorkflowStatus.EMAIL_OK, service.advance(started.workflowId, request).status)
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
}

private class InMemoryFantasyStore : WorkflowStore {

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
