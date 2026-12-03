package dev.dubec.monad.quests.presentation.active_quest

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.dubec.monad.lab.domain.LabNetworkStream
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cafe.adriel.voyager.core.model.rememberScreenModel
import cafe.adriel.voyager.core.screen.Screen
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import org.koin.core.parameter.parametersOf
import org.koin.mp.KoinPlatform.getKoin
import dev.dubec.monad.quests.data.dto.TaskStatus
import dev.dubec.monad.quests.presentation.components.StepRouter
import dev.dubec.monad.quests.presentation.components.QuestStepProgress
import dev.dubec.monad.quests.presentation.components.CollapsedStepRow
import dev.dubec.monad.quests.presentation.quest_completed.QuestCompletedScreen
import dev.dubec.monad.quests.presentation.quest_ended.QuestEndedEarlyScreen

/**
 * @param preScannedValue the code the participant scanned to get here — a marker card or a node
 *   sticker read by the phone camera outside the app (IP-140). It is offered to every step, and
 *   only a probe whose targets accept it will consume it, so it can never satisfy a step the
 *   participant did not stand in front of. Null on every other entry path.
 */
data class ActiveQuestScreen(
    val questId: String,
    val preScannedValue: String? = null,
) : Screen {
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val screenModel = rememberScreenModel {
            getKoin().get<ActiveQuestScreenModel> { parametersOf(questId) }
        }
        val state by screenModel.state.collectAsState()

        // Focus rail (IP-140 UX pass). One card open at a time, and the screen brings
        // it into view when the step advances — a participant walking a 22-step hunt
        // should never have to hunt for the step as well as the node.
        val stepScroll = rememberScrollState()
        var expandedOverride by remember { mutableStateOf<Int?>(null) }
        var activeStepOffset by remember { mutableStateOf(0f) }
        val liveIndex = state.tasks.indexOfFirst { it.status != TaskStatus.COMPLETED }

        // The lab-network stream stops when the app leaves the foreground. iOS throttles a
        // background socket, so the stream would turn into an irregular trickle that the analysis
        // cannot tell from a weak link. The stop is recorded with its reason; a join step that is
        // still open offers Try again when the player comes back.
        // The process scope, not a composition scope: the stop must finish leaving the network
        // even if the screen is disposed while it runs.
        val labNetwork = remember { getKoin().get<LabNetworkStream>() }
        val processScope = remember { getKoin().get<CoroutineScope>() }
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
            processScope.launch { labNetwork.stop("app left the foreground") }
        }

        LaunchedEffect(liveIndex) {
            // Keyed on the step, not on the offset: re-running whenever a card resized
            // would yank the view mid-countdown. A short settle lets the new card lay
            // out before its position is read.
            if (liveIndex > 0) {
                delay(120)
                stepScroll.animateScrollTo((activeStepOffset - 24f).coerceAtLeast(0f).toInt())
            }
        }

        // Navigate home when requested
        LaunchedEffect(state.shouldNavigateHome) {
            if (state.shouldNavigateHome) {
                navigator.popUntilRoot()
            }
        }

        // Navigate to ended early screen when quest is ended early
        LaunchedEffect(state.navigateToEndedEarlyScreen) {
            if (state.navigateToEndedEarlyScreen) {
                navigator.replace(
                    QuestEndedEarlyScreen(
                        questId = questId,
                        enrollmentId = state.enrollmentId,
                        userName = state.userName,
                        startTime = state.startTime
                    )
                )
            }
        }

        // Navigate to completed screen when quest is completed
        LaunchedEffect(state.navigateToCompletedScreen) {
            if (state.navigateToCompletedScreen) {
                navigator.replace(
                    QuestCompletedScreen(
                        questId = questId,
                        enrollmentId = state.enrollmentId,
                        userName = state.userName,
                        startTime = state.startTime,
                        uploadAlreadyCompleted = true,
                        pointsEarned = state.pointsEarned,
                    )
                )
            }
        }

        // Upload progress dialog
        if (state.isUploading) {
            Dialog(
                onDismissRequest = { },
                properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CircularProgressIndicator(
                            color = Color(0xFF22C55E),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = "Sending your data",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0F142F)
                        )
                        Text(
                            text = state.uploadProgress,
                            fontSize = 14.sp,
                            color = Color(0xFF6B7280),
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Error dialog
        if (state.completionError != null) {
            AlertDialog(
                onDismissRequest = { screenModel.onEvent(ActiveQuestEvent.DismissCompletionError) },
                title = {
                    Text(
                        text = "Not sent yet",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Text(text = state.completionError ?: "An error occurred")
                },
                confirmButton = {
                    Button(
                        onClick = { screenModel.onEvent(ActiveQuestEvent.RetryUpload) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5B6ECC))
                    ) {
                        Text("Try again", color = Color.White)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { screenModel.onEvent(ActiveQuestEvent.DismissCompletionError) }
                    ) {
                        Text("Later", color = Color(0xFF6B7280))
                    }
                }
            )
        }

        // Final refusal: the run is closed on the phone, so there is nothing to retry.
        if (state.completionRefusal != null) {
            AlertDialog(
                onDismissRequest = { screenModel.onEvent(ActiveQuestEvent.AcknowledgeCompletionRefusal) },
                title = {
                    Text(
                        text = "Could not be sent",
                        fontWeight = FontWeight.SemiBold
                    )
                },
                text = {
                    Text(text = state.completionRefusal ?: "")
                },
                confirmButton = {
                    Button(
                        onClick = { screenModel.onEvent(ActiveQuestEvent.AcknowledgeCompletionRefusal) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5B6ECC))
                    ) {
                        Text("OK", color = Color.White)
                    }
                }
            )
        }

        // End quest confirmation dialog
        if (state.showEndQuestConfirmation) {
            AlertDialog(
                onDismissRequest = { screenModel.onEvent(ActiveQuestEvent.DismissEndQuestConfirmation) },
                icon = {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = "Warning",
                        tint = Color(0xFFF59E0B),
                        modifier = Modifier.size(48.dp)
                    )
                },
                title = {
                    Text(
                        text = "End the quest?",
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center
                    )
                },
                text = {
                    Text(
                        text = "What you did so far is kept. You get fewer points.",
                        textAlign = TextAlign.Center
                    )
                },
                confirmButton = {
                    Button(
                        onClick = { screenModel.onEvent(ActiveQuestEvent.ConfirmEndQuest) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                    ) {
                        Text("End", color = Color.White)
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { screenModel.onEvent(ActiveQuestEvent.DismissEndQuestConfirmation) }
                    ) {
                        Text("Keep going", color = Color(0xFF5B6ECC))
                    }
                }
            )
        }

        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            ActiveQuestTopBar(
                title = state.questName
            )
            when {
                state.isLoading -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = Color(0xFF5B6ECC))
                    }
                }
                state.error != null -> {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Text(
                                text = state.error ?: "Unknown error",
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 16.sp,
                                textAlign = TextAlign.Center
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                TextButton(onClick = { navigator.pop() }) {
                                    Text("Back", color = Color(0xFF6B7280))
                                }
                                Button(
                                    onClick = { screenModel.onEvent(ActiveQuestEvent.RetryLoad) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5B6ECC))
                                ) {
                                    Text("Try again", color = Color.White)
                                }
                            }
                        }
                    }
                }
                else -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.background)
                            .verticalScroll(stepScroll)
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // Non-fatal instrument failure: the radio did not start, but the quest is
                        // still walkable. Shown as a banner above the steps rather than instead of
                        // them — replacing the list stranded the participant with no way forward.
                        state.instrumentWarning?.let { warning ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFFFEF3C7), RoundedCornerShape(8.dp))
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Recording did not start.",
                                    color = Color(0xFF92400E),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = "Check that Bluetooth is on, then tap Retry. ($warning)",
                                    color = Color(0xFF92400E),
                                    fontSize = 13.sp
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Button(
                                        onClick = { screenModel.onEvent(ActiveQuestEvent.RetryInstrument) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF92400E))
                                    ) {
                                        Text("Retry", color = Color.White)
                                    }
                                    TextButton(onClick = {
                                        screenModel.onEvent(ActiveQuestEvent.DismissInstrumentWarning)
                                    }) {
                                        Text("Hide", color = Color(0xFF92400E))
                                    }
                                }
                            }
                        }

                        // The step you are on: the first that is not done. Everything before
                        // it collapses to a tick, everything after it to a number.
                        val activeIndex = state.tasks
                            .indexOfFirst { it.status != TaskStatus.COMPLETED }
                            .let { if (it < 0) state.tasks.lastIndex else it }
                        val doneCount = state.tasks.count { it.status == TaskStatus.COMPLETED }

                        if (state.tasks.size > 3) {
                            // Only when there is something to lose track of. A three-step quest
                            // shows its own progress by being three steps long, and a bar over
                            // the top of it is furniture.
                            QuestStepProgress(done = doneCount, total = state.tasks.size)
                        }

                        state.tasks.forEachIndexed { index, task ->
                            val isOpen = index == activeIndex || index == expandedOverride
                            if (!isOpen) {
                                CollapsedStepRow(
                                    stepNumber = index + 1,
                                    task = task,
                                    onClick = { expandedOverride = index },
                                )
                                return@forEachIndexed
                            }

                            Box(
                                modifier = Modifier.onGloballyPositioned { coords ->
                                    // Remembered so the screen can bring the open card to the
                                    // top when the step advances. Measured rather than
                                    // computed: cards differ in height by hundreds of pixels
                                    // (a camera preview against a one-line instruction), so
                                    // any arithmetic over an assumed row height would drift.
                                    if (index == activeIndex) activeStepOffset = coords.positionInParent().y
                                }
                            ) {
                                StepRouter(
                                    stepNumber = index + 1,
                                    task = task,
                                    onComplete = { stepData ->
                                        expandedOverride = null
                                        screenModel.onEvent(
                                            ActiveQuestEvent.CompleteTask(index, stepData)
                                        )
                                    },
                                    // Offered to every step and consumed by at most one: a probe
                                    // matches it against its own targets, and everything else
                                    // ignores it. Only the first pending step may take it, so a
                                    // scan cannot satisfy a later leg of a treasure hunt the
                                    // participant has not walked to yet.
                                    preScannedValue = preScannedValue?.takeIf { index == activeIndex },
                                )
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                if (state.allTasksCompleted) {
                    Button(
                        onClick = { screenModel.onEvent(ActiveQuestEvent.SubmitQuest) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF22C55E)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudUpload,
                            contentDescription = "Upload",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Finish and send",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    }
                } else {
                    TextButton(onClick = {
                        screenModel.onEvent(ActiveQuestEvent.ShowEndQuestConfirmation)
                    }) {
                        Text(
                            text = "End quest",
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.error,
                            textDecoration = TextDecoration.Underline
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveQuestTopBar(
    title: String
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFFFFFFF))
            .displayCutoutPadding()
            .statusBarsPadding()
            .padding(top = 16.dp)
            .height(70.dp)
            .shadow(
                elevation = 1.dp,
                shape = RoundedCornerShape(0.dp),
                clip = false,
                ambientColor = Color.Black.copy(alpha = 0.05f),
                spotColor = Color.Black.copy(alpha = 0.05f)
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF22C55E))
            )
            Text(
                text = title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.Black
            )
        }
    }
}

