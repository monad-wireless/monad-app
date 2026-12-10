package dev.dubec.monad.home.presentation

import cafe.adriel.voyager.core.model.StateScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.ServerResponseException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import dev.dubec.monad.ble.domain.BleAdvertisement
import dev.dubec.monad.ble.domain.BleScanner
import dev.dubec.monad.core.domain.bluetooth.BluetoothStateChecker
import dev.dubec.monad.core.domain.toast.ToastManager
import dev.dubec.monad.auth.data.repository.UserRepository
import dev.dubec.monad.auth.domain.OperatorAccess
import dev.dubec.monad.home.data.api.QuestsService
import dev.dubec.monad.profile.data.api.ProfileService
import dev.dubec.monad.home.presentation.model.QuestCardDt
import io.github.aakira.napier.Napier
import dev.dubec.monad.lab.data.LabSessionRecovery
import dev.dubec.monad.lab.domain.LabInstrument
import dev.dubec.monad.lab.domain.CheckInService
import dev.dubec.monad.quests.domain.QuestSessionCoordinator

class HomeScreenModel(
    private val bleScanner: BleScanner,
    private val bluetoothStateChecker: BluetoothStateChecker,
    private val toastManager: ToastManager,
    private val questsService: QuestsService,
    private val instrument: LabInstrument,
    private val sessionCoordinator: QuestSessionCoordinator,
    private val userRepository: UserRepository,
    private val recovery: LabSessionRecovery,
    private val operatorAccess: OperatorAccess,
    private val checkIn: CheckInService,
    private val profileService: ProfileService,
) : StateScreenModel<HomeState>(HomeState()) {

    private var scanJob: Job? = null

    private companion object {
        /**
         * The quests the board shows first, in this order (researcher's choice: Counting
         * 2026-10-17, Zone count and Fingerprint 2026-11-23, Radio hunt on top 2026-12-09 for
         * the Open Day). Everything else follows in the server's order.
         */
        val PINNED = listOf("Radio hunt", "Counting", "Zone count", "Fingerprint")

        /** Position on the board: a pinned quest by its place in [PINNED], the rest after them. */
        fun boardRank(name: String): Int =
            PINNED.indexOfFirst { it.equals(name.trim(), ignoreCase = true) }
                .let { if (it < 0) PINNED.size else it }
    }

    init {
        // Recovery first: it is the one thing here that must happen before a new session can be
        // started, and Home is the first screen every launch passes through.
        recoverInterruptedSessions()
        loadQuests()
        observeInstrument()
        observeCheckIn()
        loadUserName()
        observeOperatorAccess()
    }

    /**
     * Which half of the app this account may see.
     *
     * Observed rather than read once, because `AuthManager.validateToken` refreshes it from
     * `/api/auth/me` on the same launch this screen is being built on, and a board that decided at
     * construction time would keep an operator's console hidden until the next cold start.
     */
    private fun observeOperatorAccess() {
        operatorAccess.isOperator
            .onEach { mutableState.value = mutableState.value.copy(isOperator = it) }
            .launchIn(screenModelScope)
    }

    private fun loadUserName() {
        screenModelScope.launch {
            val user = userRepository.getCurrentUser()
            mutableState.value = mutableState.value.copy(userName = user?.name)
        }
    }

    /**
     * The home screen's sensing indicator reflects the lab instrument rather than a separate BLE
     * collector: one source of truth for whether this phone is currently measuring anything.
     */
    private fun observeInstrument() {
        instrument.state
            .onEach { instrumentState ->
                mutableState.value = mutableState.value.copy(
                    beaconCount = instrumentState.beaconCount,
                    isInstrumentRunning = instrumentState.isRunning,
                )
            }
            .launchIn(screenModelScope)

        // Per-stream liveness, so the first screen can distinguish "running" from "running and
        // actually producing" — the difference an overnight capture at 11.6 % delivery did not have
        // a way to express.
        instrument.health
            .onEach { mutableState.value = mutableState.value.copy(health = it) }
            .launchIn(screenModelScope)

        screenModelScope.launch {
            mutableState.value = mutableState.value.copy(
                unsyncedSessions = sessionCoordinator.unsyncedSessions()
            )
        }
    }

    /**
     * Rescue sessions the process did not survive.
     *
     * Runs here because Home is the first screen after login on every launch, and a session left
     * `open` is invisible to every upload path — `selectPendingUpload` takes only `closed` and
     * `failed`. Before this, an OS kill during a backgrounded session stranded the most expensive
     * artefact in the system on the device, silently and permanently.
     */
    private fun recoverInterruptedSessions() {
        screenModelScope.launch {
            val recovered = runCatching { recovery.recover() }.getOrElse {
                Napier.w("[home] session recovery failed: ${it.message}")
                emptyList()
            }
            if (recovered.isEmpty()) return@launch
            mutableState.value = mutableState.value.copy(
                recoveredSessions = recovered.size,
                unsyncedSessions = sessionCoordinator.unsyncedSessions(),
            )
            toastManager.showToast(
                "${recovered.size} interrupted session(s) recovered — nothing was lost"
            )
        }
    }

    /**
     * The running check-in, and the clock that redraws it.
     *
     * Read from [CheckInService] rather than recomputed from the scan history. The service is the
     * one thing that knows a check-in is OPEN — the history says where somebody scanned, not
     * whether the visit is still being counted — and it is the same object the OS indicator and
     * the ceiling are driven from, so the card, the lock screen and the auto-close cannot disagree.
     */
    private fun observeCheckIn() {
        checkIn.state
            .onEach { mutableState.value = mutableState.value.copy(checkIn = it) }
            .launchIn(screenModelScope)

        checkIn.now
            .onEach { mutableState.value = mutableState.value.copy(nowMillis = it) }
            .launchIn(screenModelScope)
    }

    fun onEvent(event: HomeEvent) {
        when (event) {
            is HomeEvent.StartBleScan -> startScanning()
            is HomeEvent.StopBleScan -> stopScanning()
            is HomeEvent.UpdateFilter -> updateFilter(event.filterText)
            is HomeEvent.OpenQuestDetailScreen -> {
                // Navigation handled in UI
            }
            is HomeEvent.LoadQuests -> {
                loadQuests()
                loadPoints()
            }
            is HomeEvent.RefreshPoints -> loadPoints()
            is HomeEvent.RetryUploads -> retryUploads()
        }
    }

    /**
     * The earned total for the header. A failure keeps the last known value rather than showing
     * a zero the participant did not earn; the header prints a dash until a value arrives.
     */
    private fun loadPoints() {
        screenModelScope.launch {
            val token = runCatching { userRepository.getCurrentUser()?.token }.getOrNull()
            if (token.isNullOrBlank()) return@launch
            runCatching { profileService.getStats(token) }
                .onSuccess { stats ->
                    mutableState.value = mutableState.value.copy(
                        pointsEarned = stats.pointsTotal,
                        runsCompleted = stats.questsCompleted,
                    )
                }
        }
    }

    private fun loadQuests() {
        screenModelScope.launch {
            mutableState.value = mutableState.value.copy(
                isLoadingQuests = true,
                questsError = null
            )
            try {
                // With the bearer token, so an operator's own takes are in the listing at all.
                // See QuestsService.getActiveQuests: the route is public and the audience filter
                // reads the authenticated user, so an anonymous call silently loses them.
                val token = runCatching { userRepository.getCurrentUser()?.token }.getOrNull()
                val response = questsService.getActiveQuests(token)
                // The server lists by creation date. The pinned quests go on top in their own
                // order; the rest keep the server's order (sortedBy is stable).
                val quests = response.quests.map { QuestCardDt.fromDto(it) }
                    .sortedBy { boardRank(it.name) }
                mutableState.value = mutableState.value.copy(
                    quests = quests,
                    isLoadingQuests = false,
                    questsError = null
                )
            } catch (e: ClientRequestException) {
                val errorMessage = when (e.response.status.value) {
                    401 -> "Please log in again."
                    else -> "Could not load quests."
                }
                mutableState.value = mutableState.value.copy(
                    isLoadingQuests = false,
                    questsError = errorMessage
                )
            } catch (e: ServerResponseException) {
                mutableState.value = mutableState.value.copy(
                    isLoadingQuests = false,
                    questsError = "The server has a problem. Try again in a minute."
                )
            } catch (e: Exception) {
                mutableState.value = mutableState.value.copy(
                    isLoadingQuests = false,
                    questsError = "No connection. Check your internet."
                )
            }
        }
    }

    private fun updateFilter(filterText: String) {
        mutableState.value = mutableState.value.copy(
            filterText = filterText,
            filteredAdvertisements = filterAdvertisements(
                mutableState.value.advertisements,
                filterText
            )
        )
    }

    private fun filterAdvertisements(
        advertisements: List<BleAdvertisement>,
        filterText: String
    ): List<BleAdvertisement> {
        if (filterText.isBlank()) {
            return advertisements
        }

        val filter = filterText.lowercase().trim()
        return advertisements.filter { ad ->
            // Filter by name
            ad.name?.lowercase()?.contains(filter) == true ||
            // Filter by address/identifier
            ad.address.lowercase().contains(filter) ||
            // Filter by service UUIDs
            ad.serviceUuids?.any { uuid ->
                uuid.lowercase().contains(filter)
            } == true
        }
    }

    private fun startScanning() {
        if (mutableState.value.isScanning) return

        screenModelScope.launch {
            bleScanner.startScanning()
        }

        // Listen to scanning state
        bleScanner.isScanning
            .onEach { isScanning ->
                mutableState.value = mutableState.value.copy(isScanning = isScanning)
            }
            .launchIn(screenModelScope)

        // Collect advertisements
        scanJob = bleScanner.advertisements
            .onEach { advertisement ->
                val currentAds = mutableState.value.advertisements.toMutableList()

                // Update or add the advertisement
                val existingIndex = currentAds.indexOfFirst { it.address == advertisement.address }
                if (existingIndex >= 0) {
                    currentAds[existingIndex] = advertisement
                } else {
                    currentAds.add(advertisement)
                }

                mutableState.value = mutableState.value.copy(
                    advertisements = currentAds,
                    filteredAdvertisements = filterAdvertisements(
                        currentAds,
                        mutableState.value.filterText
                    )
                )
            }
            .launchIn(screenModelScope)
    }

    private fun stopScanning() {
        scanJob?.cancel()
        scanJob = null
        bleScanner.stopScanning()
        mutableState.value = mutableState.value.copy(isScanning = false)
    }

    override fun onDispose() {
        super.onDispose()
        stopScanning()
    }

    /**
     * Drain the upload backlog. Replaces the old "export BLE, upload, clear" button, which cleared
     * local data whether or not the upload succeeded.
     */
    private fun retryUploads() {
        if (mutableState.value.isUploading) return

        screenModelScope.launch {
            mutableState.value = mutableState.value.copy(
                isUploading = true,
                uploadSuccess = null,
                uploadError = null
            )
            val uploaded = sessionCoordinator.retryUploads()
            val remaining = sessionCoordinator.unsyncedSessions()
            mutableState.value = mutableState.value.copy(
                isUploading = false,
                uploadSuccess = remaining == 0L,
                uploadError = if (remaining > 0L) "$remaining session(s) still unsynced" else null,
                unsyncedSessions = remaining,
            )
            toastManager.showToast(
                if (remaining == 0L) "Uploaded $uploaded session(s)"
                else "Uploaded $uploaded, $remaining still pending"
            )
        }
    }
}
