package dev.dubec.monad.quests.presentation.components.steps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dubec.monad.lab.domain.LabInstrument
import dev.dubec.monad.lab.domain.LabNetworkConfig
import dev.dubec.monad.lab.domain.LabNetworkStream
import dev.dubec.monad.lab.domain.LabNetworkSummary
import dev.dubec.monad.quests.data.dto.ActiveTaskDto
import dev.dubec.monad.quests.data.dto.TaskConfigParser
import dev.dubec.monad.quests.data.dto.TaskStatus
import dev.dubec.monad.quests.presentation.components.QuestStepCard
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import org.koin.compose.koinInject

/**
 * The voluntary "join the lab network" step (2026-12-03, open-day option O1).
 *
 * Two choices, and both complete the step: Join, or Not now. A join completes it only when a round
 * trip to the collector comes back; after that the stream runs in [LabNetworkStream] through the
 * later steps, and the quest end stops it. A failed join offers Try again and Continue without, so
 * the quest never waits on the network.
 *
 * The step tells the player to join only with mobile data. On iOS the join is system-wide, and a
 * phone with no mobile data loses the quest server on a network with no uplink. The live step
 * reports server reachability to the stream, which leaves the network when the server stays gone.
 */
@Composable
fun JoinLabNetworkStep(
    stepNumber: Int,
    task: ActiveTaskDto,
    onComplete: (stepData: String?) -> Unit,
    modifier: Modifier = Modifier,
    stream: LabNetworkStream = koinInject(),
    instrument: LabInstrument = koinInject(),
) {
    val config = remember(task) { TaskConfigParser.getJoinLabNetworkConfig(task) }
    val state by stream.state.collectAsState()
    val finish by rememberUpdatedState(onComplete)
    val scope = rememberCoroutineScope()
    var completed by remember(task.stepCompletionId) { mutableStateOf(false) }

    val stepId = task.stepCompletionId
    val active = task.status == TaskStatus.ACTIVE
    val mine = stepId != null && state.stepCompletionId == stepId

    // Complete on the first verified round trip. The stream keeps running after this.
    LaunchedEffect(mine, state.phase) {
        if (active && mine && state.phase == LabNetworkStream.Phase.CONNECTED && !completed) {
            completed = true
            finish(choiceJson("joined"))
        }
    }

    QuestStepCard(
        stepNumber = stepNumber,
        title = task.name,
        description = task.description,
        status = task.status,
        modifier = modifier,
        content = if (!active) null else {
            {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (config == null || !config.isUsable || stepId == null) {
                        Line("This step is set up wrong. You can continue without it.", RED)
                        ActionButton("Continue", primary = true, enabled = !completed) {
                            completed = true
                            finish(choiceJson("skipped"))
                        }
                        return@Column
                    }

                    Line(
                        "Optional. Your phone joins the lab network \"${config.ssid}\" and sends small " +
                            "packets to a sensor while you play. The network has no internet, so join " +
                            "only if your phone has mobile data. Your phone leaves the network when the " +
                            "quest ends.",
                        SLATE,
                    )

                    val phase = if (mine) state.phase else LabNetworkStream.Phase.IDLE
                    when (phase) {
                        LabNetworkStream.Phase.JOINING ->
                            Line("Joining ${config.ssid}… your phone may ask you to confirm.", INDIGO)
                        LabNetworkStream.Phase.WAITING_FOR_REPLY ->
                            Line("Joined. Waiting for the sensor to answer…", INDIGO)
                        LabNetworkStream.Phase.CONNECTED ->
                            Line("Connected.", GREEN)
                        LabNetworkStream.Phase.FAILED, LabNetworkStream.Phase.LEFT, LabNetworkStream.Phase.LOST ->
                            Line("Not connected: ${state.reason ?: "no answer"}.", RED)
                        LabNetworkStream.Phase.IDLE -> Unit
                    }

                    val busy = phase == LabNetworkStream.Phase.JOINING || phase == LabNetworkStream.Phase.WAITING_FOR_REPLY
                    val retry = phase == LabNetworkStream.Phase.FAILED || phase == LabNetworkStream.Phase.LEFT
                    ActionButton(if (retry) "Try again" else "Join", primary = true, enabled = !busy && !completed) {
                        scope.launch {
                            stream.join(
                                stepCompletionId = stepId,
                                config = LabNetworkConfig(
                                    ssid = config.ssid,
                                    passphrase = config.passphrase,
                                    collectorHost = config.collectorHost,
                                    collectorPort = config.collectorPort,
                                    rateHz = config.rateHz.toDouble(),
                                    payloadBytes = config.payloadBytes,
                                    offlineLeaveSeconds = config.offlineLeaveSeconds,
                                ),
                                participantId = instrument.state.value.request?.participantId.orEmpty(),
                            )
                        }
                    }
                    ActionButton(if (retry) "Continue without" else "Not now", primary = false, enabled = !completed) {
                        completed = true
                        scope.launch {
                            if (mine) stream.stop("player chose to continue without", playerSkipped = true)
                            finish(choiceJson("skipped"))
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun Line(text: String, color: Color) {
    Text(text = text, fontSize = 14.sp, lineHeight = 20.sp, color = color)
}

private val summaryJson = Json { encodeDefaults = true }

/** The step's own record at completion. The quest end replaces a join's record with the full one. */
private fun choiceJson(choice: String): String =
    summaryJson.encodeToString(LabNetworkSummary.serializer(), LabNetworkSummary(choice = choice))

private val SLATE = Color(0xFF334155)
private val INDIGO = Color(0xFF3730A3)
private val GREEN = Color(0xFF166534)
private val RED = Color(0xFF991B1B)
