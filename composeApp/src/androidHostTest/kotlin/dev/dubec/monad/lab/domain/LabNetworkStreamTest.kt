package dev.dubec.monad.lab.domain

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The voluntary lab-network stream: what counts as connected, when it leaves, what it records. */
class LabNetworkStreamTest {

    private class FakeRadio(
        var joinResult: Result<Unit> = Result.success(Unit),
        /** Replies, in order. When empty, every further round trip fails. */
        val replies: ArrayDeque<Boolean> = ArrayDeque(),
    ) : LabNetworkRadio {
        val calls = mutableListOf<String>()
        var streaming = false

        override suspend fun join(ssid: String, passphrase: String): Result<Unit> {
            calls += "join:$ssid"
            return joinResult
        }

        override fun open(host: String, port: Int): Result<String> {
            calls += "open:$host:$port"
            return Result.success("en0 (fake)")
        }

        override fun announce(sessionId: ByteArray, participantId: String, rateHz: Double) {
            calls += "announce"
        }

        override suspend fun roundTrip(sessionId: ByteArray): Result<ClockEstimate> =
            if (replies.removeFirstOrNull() == true) {
                Result.success(ClockEstimate(offsetNanos = 1_000_000, delayNanos = 2_000_000, skewPpm = 0.0, anchorNanos = 0, samples = 5))
            } else {
                Result.failure(IllegalStateException("timeout"))
            }

        override fun startStream(sessionId: ByteArray, rateHz: Double, payloadBytes: Int, maxSeconds: Int): Result<Unit> {
            calls += "stream:$rateHz:$payloadBytes"
            streaming = true
            return Result.success(Unit)
        }

        override fun streamStats(): TrafficStats = TrafficStats.IDLE.copy(sent = if (streaming) 100 else 0)

        override fun close() {
            calls += "close"
            streaming = false
        }

        override suspend fun leave(ssid: String) {
            calls += "leave:$ssid"
        }
    }

    private val config = LabNetworkConfig(
        ssid = "monad-link",
        passphrase = "correct-horse",
        collectorHost = "10.149.0.1",
        offlineLeaveSeconds = 1,
    )

    private val fast = LabNetworkStream.Timing(
        connectWindowMillis = 200,
        connectRetryMillis = 20,
        checkEveryMillis = 30,
        lostAfterFailures = 2,
    )

    private val markers = mutableListOf<String>()
    private var wall = 1_000L

    private fun stream(radio: LabNetworkRadio) = LabNetworkStream(
        radio = radio,
        markers = { label, _ -> markers += label },
        timing = fast,
        wallMillis = { wall },
        monoNanos = { System.nanoTime() },
    )

    private suspend fun LabNetworkStream.awaitPhase(phase: LabNetworkStream.Phase) {
        withTimeout(3_000) { while (state.value.phase != phase) delay(5) }
    }

    @Test
    fun `connected only after a round trip comes back, then the stream starts`() = runBlocking {
        val radio = FakeRadio(replies = ArrayDeque(listOf(false, false, true, true, true, true, true, true)))
        val s = stream(radio)

        s.join("step-1", config, "p-1")
        s.awaitPhase(LabNetworkStream.Phase.CONNECTED)

        assertTrue(radio.calls.contains("stream:50.0:200"))
        assertEquals(
            listOf("lab_network:join_requested", "lab_network:joined", "lab_network:socket_open", "lab_network:connected"),
            markers.take(4),
        )
        s.stop("test")
        assertEquals(LabNetworkStream.Phase.LEFT, s.state.value.phase)
        assertTrue(radio.calls.containsAll(listOf("close", "leave:monad-link")))
    }

    @Test
    fun `no reply in the connect window fails and leaves the network`() = runBlocking {
        val radio = FakeRadio()
        val s = stream(radio)

        s.join("step-1", config, "p-1")
        s.awaitPhase(LabNetworkStream.Phase.FAILED)

        assertTrue(s.state.value.reason!!.startsWith("no reply from 10.149.0.1:9998"))
        assertTrue("leave:monad-link" in radio.calls)
        assertTrue(radio.calls.none { it.startsWith("stream:") }, "a phone that never got an answer must not stream")
    }

    @Test
    fun `a refused join fails without opening a socket`() = runBlocking {
        val radio = FakeRadio(joinResult = Result.failure(IllegalStateException("user cancelled")))
        val s = stream(radio)

        s.join("step-1", config, "p-1")
        s.awaitPhase(LabNetworkStream.Phase.FAILED)

        assertTrue(s.state.value.reason!!.contains("user cancelled"))
        assertTrue(radio.calls.none { it.startsWith("open:") })
    }

    @Test
    fun `failed checks mark the stream lost, and a reply regains it`() = runBlocking {
        val radio = FakeRadio(replies = ArrayDeque(listOf(true, false, false, true)))
        val s = stream(radio)

        s.join("step-1", config, "p-1")
        s.awaitPhase(LabNetworkStream.Phase.LOST)
        radio.replies.addAll(List(100) { true })
        s.awaitPhase(LabNetworkStream.Phase.CONNECTED)

        assertTrue("lab_network:lost" in markers)
        assertTrue("lab_network:regained" in markers)
        s.stop("test")
    }

    @Test
    fun `the phone leaves when the quest server stays unreachable`() = runBlocking {
        val radio = FakeRadio(replies = ArrayDeque(List(200) { true }))
        val s = stream(radio)

        s.join("step-1", config, "p-1")
        s.awaitPhase(LabNetworkStream.Phase.CONNECTED)
        s.reportServerReachable(false)
        wall += 1_500 // past offline_leave_seconds = 1
        s.awaitPhase(LabNetworkStream.Phase.LEFT)

        assertTrue(s.state.value.reason!!.contains("quest server unreachable"))
        assertTrue("leave:monad-link" in radio.calls)
    }

    @Test
    fun `the summary carries the events for its own step only`() = runBlocking {
        val radio = FakeRadio(replies = ArrayDeque(List(200) { true }))
        val s = stream(radio)

        s.join("step-1", config, "p-1")
        s.awaitPhase(LabNetworkStream.Phase.CONNECTED)
        s.stop("quest finished")

        assertNull(s.summaryJson("another-step"))
        val summary = Json.decodeFromString(LabNetworkSummary.serializer(), s.summaryJson("step-1")!!)
        assertEquals("joined", summary.choice)
        assertEquals("left", summary.phase)
        assertEquals("quest finished", summary.reason)
        assertEquals("10.149.0.1:9998", summary.collector)
        assertEquals("left", summary.events.last().kind)
        assertEquals(100, summary.sent)
    }

    @Test
    fun `a player who gives up after a failed join is recorded as skipped`() = runBlocking {
        val radio = FakeRadio()
        val s = stream(radio)

        s.join("step-1", config, "p-1")
        s.awaitPhase(LabNetworkStream.Phase.FAILED)
        s.stop("player chose to continue without", playerSkipped = true)

        val summary = Json.decodeFromString(LabNetworkSummary.serializer(), s.summaryJson("step-1")!!)
        assertEquals("skipped", summary.choice)
        assertEquals("failed", summary.phase)
    }

    @Test
    fun `stop is safe twice and a second join while active is ignored`() = runBlocking {
        val radio = FakeRadio(replies = ArrayDeque(List(200) { true }))
        val s = stream(radio)

        s.join("step-1", config, "p-1")
        s.join("step-1", config, "p-1")
        s.awaitPhase(LabNetworkStream.Phase.CONNECTED)
        s.stop("first")
        s.stop("second")

        assertEquals(1, radio.calls.count { it.startsWith("join:") })
        assertEquals("first", s.state.value.reason)
    }
}
