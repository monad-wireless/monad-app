package dev.dubec.monad.lab.domain

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import androidx.core.content.ContextCompat
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import dev.dubec.monad.core.util.ContextProvider

/**
 * Android broadcaster: `BluetoothLeAdvertiser`, non-connectable legacy advertising.
 *
 * Since 1.2.0+31 the request's interval and power are not used: Android always advertises in the
 * LOW_LATENCY bucket at TX_POWER_HIGH (see [start]). The report carries the bucket and power the
 * platform confirmed in `onStartSuccess`. The frame is a single 128-bit service
 * UUID (18 bytes of AD), which fits the 31-byte legacy budget with the flags; device name and TX
 * power AD are excluded to keep it that way.
 */
actual class IdentityBroadcaster {

    private var advertiser: BluetoothLeAdvertiser? = null
    private var callback: AdvertiseCallback? = null

    private val _isBroadcasting = MutableStateFlow(false)
    actual val isBroadcasting: Flow<Boolean> = _isBroadcasting.asStateFlow()

    actual suspend fun start(request: BroadcastRequest): Result<BroadcastReport> {
        if (_isBroadcasting.value) {
            return Result.failure(IllegalStateException("already broadcasting"))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !hasPermission(Manifest.permission.BLUETOOTH_ADVERTISE)
        ) {
            return Result.failure(SecurityException("BLUETOOTH_ADVERTISE not granted"))
        }
        val adapter = bluetoothManager()?.adapter
            ?: return Result.failure(IllegalStateException("no Bluetooth adapter"))
        // Null both when the hardware cannot advertise and when Bluetooth is off — the user-facing
        // remedy is the same ("turn Bluetooth on"), so one message covers both honestly.
        val leAdvertiser = adapter.bluetoothLeAdvertiser
            ?: return Result.failure(IllegalStateException("advertiser unavailable (Bluetooth off, or unsupported hardware)"))

        val uuid = runCatching { ParcelUuid.fromString(request.serviceUuid) }.getOrElse {
            return Result.failure(IllegalArgumentException("malformed service UUID: ${request.serviceUuid}"))
        }

        // 2026-12-13: always the fastest bucket at the highest power, whatever was requested. On
        // the 11 Dec Open Day the nodes heard Android frames at a median 0.53 Hz against 14.4 Hz for
        // iPhone, with RSSI only ~3 dB lower: the loss was in how often a frame arrived. The request
        // ("balanced", "medium") stays in the report as requested_interval_ms; the report's
        // accepted values are what went on air.
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .setTimeout(0)
            .build()
        val data = AdvertiseData.Builder()
            .addServiceUuid(uuid)
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .build()

        val started = CompletableDeferred<Result<AdvertiseSettings?>>()
        val advertiseCallback = object : AdvertiseCallback() {
            override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
                started.complete(Result.success(settingsInEffect))
            }

            override fun onStartFailure(errorCode: Int) {
                started.complete(Result.failure(IllegalStateException(describeFailure(errorCode))))
            }
        }

        callback = advertiseCallback
        advertiser = leAdvertiser
        runCatching { leAdvertiser.startAdvertising(settings, data, advertiseCallback) }
            .onFailure { return Result.failure(it) }

        val outcome = withTimeoutOrNull(START_TIMEOUT_MILLIS) { started.await() }
            ?: Result.failure(IllegalStateException("advertiser gave no answer within ${START_TIMEOUT_MILLIS} ms"))

        return outcome.fold(
            onSuccess = { inEffect ->
                _isBroadcasting.value = true
                // The platform's own answer when it gives one; the forced values otherwise.
                val bucket = modeLabel(inEffect?.mode ?: AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                val power = powerLabel(inEffect?.txPowerLevel ?: AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                Napier.i("[lab] android broadcast on air: ${request.serviceUuid} ($bucket, $power)")
                Result.success(
                    BroadcastReport(
                        serviceUuid = request.serviceUuid,
                        requestedIntervalMs = request.intervalMs,
                        acceptedInterval = bucket,
                        txPower = power,
                        foregroundOnly = false,
                        notes = listOf(
                            "legacy ADV_NONCONN_IND, 128-bit service UUID",
                            "requested tx_power ${request.txPower}; android forces low_latency + high since 1.2.0+31",
                        ),
                    )
                )
            },
            onFailure = {
                stop()
                Result.failure(it)
            },
        )
    }

    actual fun stop() {
        val leAdvertiser = advertiser
        val advertiseCallback = callback
        if (leAdvertiser != null && advertiseCallback != null) {
            // Throws SecurityException when Bluetooth was toggled off underneath us; the
            // advertisement is already gone in that case, so the intent is satisfied either way.
            runCatching { leAdvertiser.stopAdvertising(advertiseCallback) }
        }
        advertiser = null
        callback = null
        _isBroadcasting.value = false
    }

    actual fun diagnostics(): List<String> = buildList {
        val adapter = bluetoothManager()?.adapter
        add("adapter=${adapter != null}")
        add("bluetooth_enabled=${adapter?.isEnabled == true}")
        add("advertiser=${adapter?.bluetoothLeAdvertiser != null}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add("advertise_permission=${hasPermission(Manifest.permission.BLUETOOTH_ADVERTISE)}")
        } else {
            add("advertise_permission=implicit (pre-Android 12)")
        }
        add("background=survives via the foreground service, like the witness")
    }

    private fun bluetoothManager(): BluetoothManager? =
        (ContextProvider.getContext() as Context)
            .getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(
            ContextProvider.getContext() as Context,
            permission,
        ) == PackageManager.PERMISSION_GRANTED

    private fun modeLabel(mode: Int): String = when (mode) {
        AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY -> "low_latency (~100 ms)"
        AdvertiseSettings.ADVERTISE_MODE_BALANCED -> "balanced (~250 ms)"
        AdvertiseSettings.ADVERTISE_MODE_LOW_POWER -> "low_power (~1000 ms)"
        else -> "mode $mode"
    }

    private fun powerLabel(level: Int): String = when (level) {
        AdvertiseSettings.ADVERTISE_TX_POWER_ULTRA_LOW -> "ultra_low"
        AdvertiseSettings.ADVERTISE_TX_POWER_LOW -> "low"
        AdvertiseSettings.ADVERTISE_TX_POWER_MEDIUM -> "medium"
        AdvertiseSettings.ADVERTISE_TX_POWER_HIGH -> "high"
        else -> "level $level"
    }

    private fun describeFailure(errorCode: Int): String = when (errorCode) {
        AdvertiseCallback.ADVERTISE_FAILED_DATA_TOO_LARGE -> "advertise failed: data too large"
        AdvertiseCallback.ADVERTISE_FAILED_TOO_MANY_ADVERTISERS -> "advertise failed: too many advertisers"
        AdvertiseCallback.ADVERTISE_FAILED_ALREADY_STARTED -> "advertise failed: already started"
        AdvertiseCallback.ADVERTISE_FAILED_INTERNAL_ERROR -> "advertise failed: internal error"
        AdvertiseCallback.ADVERTISE_FAILED_FEATURE_UNSUPPORTED -> "advertise failed: unsupported on this hardware"
        else -> "advertise failed: code $errorCode"
    }

    private companion object {
        const val START_TIMEOUT_MILLIS = 5_000L
    }
}
