package dev.dubec.monad.profile.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Accessibility
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.dubec.monad.profile.data.dto.HistoryEntryDto
import dev.dubec.monad.profile.data.dto.ProfileStatsDto
import dev.dubec.monad.profile.domain.Badge
import dev.dubec.monad.profile.domain.Progress

/**
 * The participant's progress page (IP-145, redesigned 2026-12-10).
 *
 * A vertical scroll of panels in the sibling app's card language — see [DashboardCard]. In order:
 *
 *  1. **Level.** The level and its title, and a bar to the next one. It reads lifetime points
 *     only (`Progress`), so it never goes down.
 *  2. **Figures.** Points, completed quests, runs.
 *  3. **Badges.** Earned from what the account has done; locked ones say how to get them.
 *  4. **Measurements**, only for an account that has stood still for one: the six-week chart and
 *     the totals. A visitor's quests (Radio hunt, Counting) produce none, and a wall of zeros
 *     would read as "you did nothing".
 *  5. **Recent quests.**
 *
 * The library coverage map is gone (2026-12-10, the researcher's request).
 *
 * EXP-012 (preregistered) studies visible points; this redesign changes what is visible, and the
 * build number (1.2.0+29) is the record of when.
 */
@Composable
fun ContributionSection(
    stats: ProfileStatsDto?,
    isLoading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        when {
            isLoading -> Box(
                modifier = Modifier.fillMaxWidth().height(180.dp),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator(strokeWidth = 2.dp) }

            error != null || stats == null -> DashboardCard("Your progress") {
                // No figures beside an error. A dashboard showing a stale total under a red
                // banner is the screenshot somebody believes.
                Text("Could not load this.", fontSize = 15.sp, color = Color(0xFF475569))
                TextButton(onClick = onRetry, contentPadding = PaddingValues(0.dp)) {
                    Text("Try again")
                }
            }

            else -> {
                val progress = Progress.from(stats)
                LevelCard(progress)

                DashboardCard("Your numbers") {
                    Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                        Figure(formatPoints(progress.pointsShown), "points")
                        Figure(stats.questsCompleted.toString(), "quests done")
                        // A backend that does not send `runs_total` gets no made-up zero.
                        stats.runsTotal?.let { Figure(it.toString(), "runs started") }
                    }
                }

                if (stats.questsCompleted == 0) DashboardCard("Your first quest is waiting") {
                    // The screen most visitors see first. An invitation, not a wall of zeros.
                    Text(
                        text = "Pick a quest on the home screen. Radio hunt is at the top: find a " +
                            "hidden card with nothing but radio. Every finished quest moves you " +
                            "towards the next level and unlocks badges.",
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        color = Color(0xFF64748B),
                    )
                }

                BadgesCard(progress)

                if (stats.contribution.dwells > 0) {
                    DashboardCard("Measurements · last 6 weeks") {
                        ActivityChart(stats.activity)
                    }
                    DashboardCard("Totals") {
                        Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
                            Figure(formatDuration(stats.contribution.dwellSeconds), "standing still")
                            Figure(stats.contribution.dwells.toString(), "measurements")
                            Figure(stats.contribution.distinctPoints.toString(), "points visited")
                        }
                        Text(
                            text = "Each measurement is a moment when the radio was recorded and " +
                                "somebody knew exactly where you were. That pairing is the experiment.",
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = Color(0xFF94A3B8),
                        )
                    }
                }

                if (stats.history.isNotEmpty()) {
                    DashboardCard("Recent quests") {
                        stats.history.take(8).forEach { HistoryRow(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun LevelCard(progress: Progress) {
    val level = progress.level
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Brush.linearGradient(listOf(MonadAccent, Color(0xFF3F4FB0))))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
                    .border(2.dp, Color.White.copy(alpha = 0.7f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(level.number.toString(), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("LEVEL ${level.number}", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = 0.75f), letterSpacing = 1.sp)
                Text(level.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White)
            }
        }
        // The bar: a track and a fill, drawn with layout like ActivityChart.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(Color.White.copy(alpha = 0.22f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(level.fraction(progress.lifetimePoints).coerceAtLeast(0.02f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.White),
            )
        }
        val next = progress.nextLevel
        Text(
            text = if (next == null) {
                "Top level. The answer was 42 all along."
            } else {
                val missing = next.floor - progress.lifetimePoints
                "${formatPoints(missing)} points to level ${next.number} · ${next.title}"
            },
            fontSize = 13.sp,
            color = Color.White.copy(alpha = 0.9f),
        )
    }
}

@Composable
private fun BadgesCard(progress: Progress) {
    DashboardCard("Badges · ${progress.badgesEarned} of ${progress.badges.size}") {
        progress.badges.chunked(4).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { badge -> BadgeTile(badge, Modifier.weight(1f)) }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun BadgeTile(badge: Badge, modifier: Modifier = Modifier) {
    val tint = if (badge.earned) MonadAccent else Color(0xFFCBD5E1)
    Column(
        modifier = modifier.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (badge.earned) Color(0xFFE0E7FF) else Color(0xFFF1F5F9))
                .border(1.5.dp, tint, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(iconFor(badge.id), contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        }
        Text(
            badge.title,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (badge.earned) MonadInk else Color(0xFF94A3B8),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        if (!badge.earned) {
            Text(badge.hint, fontSize = 9.sp, lineHeight = 11.sp, color = Color(0xFF94A3B8), textAlign = TextAlign.Center, maxLines = 2)
        }
    }
}

private fun iconFor(id: String): ImageVector = when (id) {
    "first_quest" -> Icons.Outlined.Flag
    "radio_hunt" -> Icons.Outlined.Radar
    "counting" -> Icons.Outlined.Groups
    "answer" -> Icons.Outlined.AutoAwesome
    "regular" -> Icons.Outlined.EmojiEvents
    "statue" -> Icons.Outlined.Accessibility
    "surveyor" -> Icons.Outlined.Explore
    else -> Icons.Outlined.HourglassBottom
}

@Composable
private fun Figure(value: String, label: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(value, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = MonadInk)
        Text(label, fontSize = 11.sp, color = Color(0xFF94A3B8))
    }
}

@Composable
private fun HistoryRow(entry: HistoryEntryDto) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(entry.quest, fontSize = 14.sp, color = MonadInk, modifier = Modifier.weight(1f))
        entry.completedAt?.let {
            Text(it.take(10), fontSize = 12.sp, color = Color(0xFF94A3B8))
        }
        Spacer(Modifier.width(10.dp))
        // An enrollment from before the ledger carries no frozen award, and an em-dash says
        // so rather than printing a zero it did not earn.
        Text(
            text = entry.points?.let { "+" + formatPoints(it) } ?: "—",
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = MonadAccent,
        )
    }
}

private fun formatPoints(points: Float): String =
    if (points % 1f == 0f) points.toInt().toString() else ((points * 10).toInt() / 10f).toString()

private fun formatDuration(seconds: Int): String = when {
    seconds < 60 -> "${seconds}s"
    seconds < 3600 -> "${seconds / 60} min"
    else -> "${seconds / 3600} h ${(seconds % 3600) / 60} m"
}
