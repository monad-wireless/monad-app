package dev.dubec.monad.lab.domain

import dev.dubec.monad.core.util.currentTimeMillis
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * The voluntary "join the lab network" stream (2026-12-03, open-day option O1).
 *
 * The phone joins a fleet access point, proves a round trip to `collectord` on it, and then sends
 * paced MNDP data datagrams to it while the player does the rest of the quest. The access point
 * records CSI of every frame the phone sends. The stream is a bonus: nothing in the quest waits on
 * it, and every failure ends in [Phase.FAILED] or [Phase.LEFT] with a reason, never in an error the
 * player has to handle.
 *
 * **Separate from the illuminator role on purpose.** [LabInstrument.start] joins at session start and
 * fails the whole session when the join fails, and that session also carries the BLE broadcast the
 * radio hunt depends on. This class owns its own socket, clock and traffic generator through
 * [LabNetworkRadio], so its counts never reach the session sidecar as illuminator emission.
 *
 * **What "connected" means.** Only a returned clock exchange. A joined SSID is not evidence: until the
 * access point runs DHCP the phone can show the SSID and hold no usable address, and UDP `open()`
 * succeeds against a host that is not there.
 *
 * **The record.** Every transition is an [LabNetworkEvent] with both clocks. Each one is also written
 * as a session marker (label `lab_network:<kind>`), so it sits on the recording's timeline, and the
 * whole list goes into the join step's `step_data` when the quest ends ([summaryJson]). The analysis
 * keeps only the intervals between `connected` and the next `lost` or `left`.
 */
@OptIn(ExperimentalUuidApi::class)
class LabNetworkStream(
    private val radio: LabNetworkRadio,
    private val markers: LabNetworkMarkers,
    private val timing: Timing = Timing(),
    private val wallMillis: () -> Long = ::currentTimeMillis,
    private val monoNanos: () -> Long = ::monotonicNanos,
) {
    /** Intervals, injectable so a test runs in milliseconds. */
    data class Timing(
        /** How long to wait for the first reply after the join. Covers a DHCP lease. */
        val connectWindowMillis: Long = 20_000,
        /** Pause between two first-reply attempts. */
        val connectRetryMillis: Long = 2_000,
        /** How often a joined phone checks the round trip again. */
        val checkEveryMillis: Long = 10_000,
        /** Failed checks in a row before the phone counts as off the network. */
        val lostAfterFailures: Int = 3,
        /** Upper bound on one stream, so a forgotten phone stops by itself. */
        val maxStreamSeconds: Int = 3_600,
    )

    enum class Phase { IDLE, JOINING, WAITING_FOR_REPLY, CONNECTED, LOST, LEFT, FAILED }

    data class State(
        val phase: Phase = Phase.IDLE,
        /** The step this stream belongs to; null before a join. */
        val stepCompletionId: String? = null,
        /** Why the stream is in [Phase.FAILED] or [Phase.LEFT]. */
        val reason: String? = null,
        val sent: Long = 0,
        val failed: Long = 0,
    ) {
        /** True while the radio is in use and [LabNetworkStream.stop] has work to do. */
        val isActive: Boolean
            get() = phase == Phase.JOINING || phase == Phase.WAITING_FOR_REPLY ||
                phase == Phase.CONNECTED || phase == Phase.LOST
    }

    private val json = Json { encodeDefaults = true }
    private val lock = Mutex()
    private var scope: CoroutineScope? = null
    private var runJob: Job? = null
    private var config: LabNetworkConfig? = null
    private var serverOfflineSinceMillis: Long? = null

    /** Which button completed the join step: a failed join the player gave up on is `skipped`. */
    private var choice: String = "joined"

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private val _events = MutableStateFlow<List<LabNetworkEvent>>(emptyList())
    val events: StateFlow<List<LabNetworkEvent>> = _events.asStateFlow()

    /**
     * Join and start streaming in the background. Returns at once. Calling it while a stream is
     * active is ignored, so a double tap cannot open a second socket.
     */
    suspend fun join(stepCompletionId: String, config: LabNetworkConfig, participantId: String) {
        lock.withLock {
            if (_state.value.isActive) return
            this.config = config
            serverOfflineSinceMillis = null
            choice = "joined"
            _events.value = emptyList()
            _state.value = State(phase = Phase.JOINING, stepCompletionId = stepCompletionId)
            val newScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            scope = newScope
            runJob = newScope.launch { run(config, participantId) }
        }
    }

    private suspend fun run(config: LabNetworkConfig, participantId: String) {
        record("join_requested", "ssid=${config.ssid}")
        val joined = radio.join(config.ssid, config.passphrase)
        if (joined.isFailure) {
            finish(Phase.FAILED, "join failed: ${joined.exceptionOrNull()?.message ?: "unknown"}")
            return
        }
        record("joined", config.ssid)

        val bound = radio.open(config.collectorHost, config.collectorPort)
        if (bound.isFailure) {
            finish(Phase.FAILED, "socket failed: ${bound.exceptionOrNull()?.message ?: "unknown"}")
            return
        }
        record("socket_open", bound.getOrNull().orEmpty())
        _state.update { it.copy(phase = Phase.WAITING_FOR_REPLY) }

        val sessionId = Uuid.random().toByteArray()
        val deadline = monoNanos() + timing.connectWindowMillis * 1_000_000
        var first: ClockEstimate? = null
        while (first == null && monoNanos() < deadline) {
            radio.announce(sessionId, participantId, config.rateHz)
            first = radio.roundTrip(sessionId).getOrNull()
            if (first == null) delay(timing.connectRetryMillis)
        }
        if (first == null) {
            finish(Phase.FAILED, "no reply from ${config.collectorHost}:${config.collectorPort}")
            return
        }
        record("connected", "rtt_ms=${first.delayMillis} offset_ms=${first.offsetMillis}")
        _state.update { it.copy(phase = Phase.CONNECTED) }

        val started = radio.startStream(sessionId, config.rateHz, config.payloadBytes, timing.maxStreamSeconds)
        if (started.isFailure) {
            finish(Phase.FAILED, "stream refused: ${started.exceptionOrNull()?.message ?: "unknown"}")
            return
        }
        record("stream_started", "rate_hz=${config.rateHz} payload_bytes=${config.payloadBytes}")

        monitor(config, sessionId, participantId)
    }

    /** Re-check the round trip, count failures, and leave when the quest server is gone too long. */
    private suspend fun monitor(config: LabNetworkConfig, sessionId: ByteArray, participantId: String) {
        var failures = 0
        while (currentCoroutineIsActive()) {
            delay(timing.checkEveryMillis)
            val stats = radio.streamStats()
            _state.update { it.copy(sent = stats.sent, failed = stats.failed) }

            val offlineSince = serverOfflineSinceMillis
            if (offlineSince != null && wallMillis() - offlineSince >= config.offlineLeaveSeconds * 1_000L) {
                finish(Phase.LEFT, "quest server unreachable for ${config.offlineLeaveSeconds} s")
                return
            }
            if (stats.isComplete) {
                finish(Phase.LEFT, "stream reached its ${timing.maxStreamSeconds} s limit")
                return
            }

            radio.announce(sessionId, participantId, config.rateHz)
            val reply = radio.roundTrip(sessionId)
            if (reply.isSuccess) {
                if (_state.value.phase == Phase.LOST) {
                    record("regained", "after $failures failed checks")
                    _state.update { it.copy(phase = Phase.CONNECTED) }
                }
                failures = 0
            } else {
                failures++
                if (failures == timing.lostAfterFailures) {
                    record("lost", "no reply in $failures checks")
                    _state.update { it.copy(phase = Phase.LOST) }
                }
            }
        }
    }

    private suspend fun currentCoroutineIsActive(): Boolean =
        kotlin.coroutines.coroutineContext.isActive

    /**
     * Whether the quest server answered the last live sync. The live step reports it, because only
     * it knows. On iOS the join is system-wide, so a visitor with no mobile data loses the server
     * the moment the phone joins a network with no uplink; leaving after
     * [LabNetworkConfig.offlineLeaveSeconds] gives the hunt its connection back.
     */
    fun reportServerReachable(reachable: Boolean) {
        if (!_state.value.isActive) return
        serverOfflineSinceMillis = if (reachable) null else (serverOfflineSinceMillis ?: wallMillis())
    }

    /**
     * Stop streaming and leave the network. Safe to call at any time, any number of times.
     * [playerSkipped] is true when the player completed the join step with "Continue without".
     */
    suspend fun stop(reason: String, playerSkipped: Boolean = false) {
        if (playerSkipped) choice = "skipped"
        val job = lock.withLock { runJob.also { runJob = null } }
        if (job != null && job != kotlin.coroutines.coroutineContext[Job]) job.cancelAndJoin()
        if (_state.value.isActive) finish(Phase.LEFT, reason)
        lock.withLock {
            scope = null
        }
    }

    private suspend fun finish(phase: Phase, reason: String) {
        val stats = radio.streamStats()
        radio.close()
        config?.let { radio.leave(it.ssid) }
        _state.update { it.copy(phase = phase, reason = reason, sent = stats.sent, failed = stats.failed) }
        record(if (phase == Phase.FAILED) "failed" else "left", "$reason; sent=${stats.sent} failed=${stats.failed}")
        Napier.i("[lab-network] $phase: $reason")
    }

    private suspend fun record(kind: String, detail: String) {
        val event = LabNetworkEvent(kind = kind, wallMillis = wallMillis(), monoNanos = monoNanos(), detail = detail)
        _events.update { it + event }
        runCatching { markers.mark("lab_network:$kind", json.encodeToString(LabNetworkEvent.serializer(), event)) }
            .onFailure { Napier.w("[lab-network] marker dropped: ${it.message}") }
    }

    /**
     * The join step's `step_data` at quest end: the choice, the event list and the final counts.
     * Null when this stream never served [stepCompletionId].
     */
    fun summaryJson(stepCompletionId: String): String? {
        val s = _state.value
        if (s.stepCompletionId != stepCompletionId) return null
        val summary = LabNetworkSummary(
            choice = choice,
            phase = s.phase.name.lowercase(),
            reason = s.reason,
            ssid = config?.ssid.orEmpty(),
            collector = config?.let { "${it.collectorHost}:${it.collectorPort}" }.orEmpty(),
            rateHz = config?.rateHz ?: 0.0,
            sent = s.sent,
            failed = s.failed,
            events = _events.value,
        )
        return json.encodeToString(LabNetworkSummary.serializer(), summary)
    }
}

/** What a `join_lab_network` step tells the stream. The passphrase is public by decision (2026-12-03). */
data class LabNetworkConfig(
    val ssid: String,
    val passphrase: String,
    val collectorHost: String,
    val collectorPort: Int = 9998,
    val rateHz: Double = 50.0,
    val payloadBytes: Int = 200,
    val offlineLeaveSeconds: Int = 20,
)

@Serializable
data class LabNetworkEvent(
    val kind: String,
    @SerialName("wall_ms") val wallMillis: Long,
    @SerialName("mono_ns") val monoNanos: Long,
    val detail: String = "",
)

@Serializable
data class LabNetworkSummary(
    val schema: String = "monad-lab/lab-network/v1",
    /** `joined` or `skipped`. A skipped step has no events. */
    val choice: String,
    val phase: String = "",
    val reason: String? = null,
    val ssid: String = "",
    val collector: String = "",
    @SerialName("rate_hz") val rateHz: Double = 0.0,
    val sent: Long = 0,
    val failed: Long = 0,
    val events: List<LabNetworkEvent> = emptyList(),
)

/** Where the stream's events land on the recording's timeline. */
fun interface LabNetworkMarkers {
    suspend fun mark(label: String, payload: String)
}

/**
 * The radio half, behind a port so the state machine above is testable without a phone.
 *
 * [DeviceLabNetworkRadio] is the real one. It owns its own socket, clock and traffic generator.
 */
interface LabNetworkRadio {
    suspend fun join(ssid: String, passphrase: String): Result<Unit>

    /** Open a UDP socket pinned to Wi-Fi. Returns what it bound to. */
    fun open(host: String, port: Int): Result<String>

    /** Send the MNDP session announcement, so `collectord` files the stream under the participant. */
    fun announce(sessionId: ByteArray, participantId: String, rateHz: Double)

    /** One short clock burst. Success is the only evidence of a working route. */
    suspend fun roundTrip(sessionId: ByteArray): Result<ClockEstimate>

    fun startStream(sessionId: ByteArray, rateHz: Double, payloadBytes: Int, maxSeconds: Int): Result<Unit>

    fun streamStats(): TrafficStats

    /** Stop the stream and close the socket. Idempotent. */
    fun close()

    /** Forget the network this app configured, which also leaves it. */
    suspend fun leave(ssid: String)
}
