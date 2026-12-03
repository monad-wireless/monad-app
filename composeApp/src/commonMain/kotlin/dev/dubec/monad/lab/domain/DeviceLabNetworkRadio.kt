package dev.dubec.monad.lab.domain

import dev.dubec.monad.core.domain.wifi.WifiConnectionService
import dev.dubec.monad.core.domain.wifi.WifiSecurityType
import dev.dubec.monad.core.util.currentTimeMillis
import kotlinx.serialization.json.Json

/**
 * The phone's radio for [LabNetworkStream].
 *
 * It builds its own [LabDatagramSocket], [ClockSyncService] and [TrafficGenerator] instead of taking
 * the Koin singletons. Those singletons belong to [LabInstrument], which reads the generator's stats
 * into every session sidecar as illuminator emission. Sharing them would credit this stream to the
 * illuminator role.
 *
 * Android: the socket pins itself to `WifiConnectionService.boundNetwork`, a process-wide field. A
 * quest that uses this step must not also play the illuminator role, or the two joins would fight
 * over that field.
 */
class DeviceLabNetworkRadio(
    private val wifi: WifiConnectionService,
    private val environment: LabEnvironment,
) : LabNetworkRadio {

    private val socket = LabDatagramSocket()
    private val clock = ClockSyncService(socket)
    private val generator = TrafficGenerator(socket)
    private val json = Json { encodeDefaults = true }

    override suspend fun join(ssid: String, passphrase: String): Result<Unit> =
        wifi.connect(ssid, passphrase, WifiSecurityType.WPA2, joinOnce = true)

    override fun open(host: String, port: Int): Result<String> {
        // runBurst folds the previous estimate into the next one. A retry or the next quest must
        // not inherit the last join's offset and skew, the same leak LabInstrument resets for.
        clock.reset()
        return socket.open(host, port, environment.wifiInterfaceHint).map { socket.boundInterfaceDescription() }
    }

    override fun announce(sessionId: ByteArray, participantId: String, rateHz: Double) {
        val hello = SessionHello(
            participantId = participantId,
            apId = "lab_network",
            platform = environment.platform,
            appVersion = environment.appVersion,
            commandedRateHz = rateHz,
        )
        val packet = LabPacket.encode(
            type = LabPacket.TYPE_SESSION_HELLO,
            sessionId = sessionId,
            sequence = 0,
            monotonicNanos = monotonicNanos(),
            wallMillis = currentTimeMillis(),
            payload = json.encodeToString(SessionHello.serializer(), hello).encodeToByteArray(),
        )
        socket.send(packet)
    }

    override suspend fun roundTrip(sessionId: ByteArray): Result<ClockEstimate> =
        clock.runBurst(sessionId, CHECK_POLICY)

    override fun startStream(sessionId: ByteArray, rateHz: Double, payloadBytes: Int, maxSeconds: Int): Result<Unit> {
        generator.reset()
        return generator.start(
            sessionId = sessionId,
            profile = TrafficProfile(id = "lab_network", rateHz = rateHz, payloadBytes = payloadBytes, durationSeconds = maxSeconds),
        )
    }

    override fun streamStats(): TrafficStats = generator.stats.value

    override fun close() {
        generator.stop()
        socket.close()
    }

    override suspend fun leave(ssid: String) {
        wifi.forget(ssid)
    }

    private companion object {
        /**
         * A short burst: five exchanges, one second each at most. It is a liveness check that also
         * leaves a clock sample, not the instrument's twenty-exchange discipline burst.
         */
        val CHECK_POLICY = ClockSyncPolicy(burstSize = 5, burstSpacingMs = 50, timeoutMs = 1_000)
    }
}
