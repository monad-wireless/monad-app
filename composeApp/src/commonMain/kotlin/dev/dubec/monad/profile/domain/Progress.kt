package dev.dubec.monad.profile.domain

import dev.dubec.monad.profile.data.dto.ProfileStatsDto

/**
 * The progress page's rules (2026-12-10): levels and badges, derived on the phone from
 * `GET /api/me/stats`. Pure, so the rules are tested without a screen.
 *
 * The LEVEL reads the lifetime figure, `points_total`, only. It never goes down. The figure shown
 * as "points" is [Progress.pointsShown], a separate value that equals the lifetime figure unless
 * the server reports `points_available`.
 *
 * Thresholds are set by the quests a visitor can finish in one visit: Radio hunt (40) reaches
 * level 2, Radio hunt and Counting (100) reach level 4. Titles follow the instrument, from noise to
 * the whole fleet, with the website's Hitchhiker's Guide humour at the top.
 */
data class Level(val number: Int, val title: String, val floor: Int, val nextAt: Int?) {
    /** 0..1 across this level; 1 at the top level. */
    fun fraction(points: Float): Float =
        if (nextAt == null) 1f else ((points - floor) / (nextAt - floor)).coerceIn(0f, 1f)
}

data class Badge(val id: String, val title: String, val hint: String, val earned: Boolean)

data class Progress(
    val lifetimePoints: Float,
    val pointsShown: Float,
    val level: Level,
    val nextLevel: Level?,
    val badges: List<Badge>,
) {
    val badgesEarned: Int get() = badges.count { it.earned }

    companion object {
        /** (floor, title). Level n is entry n-1. */
        val LEVELS: List<Pair<Int, String>> = listOf(
            0 to "Static Noise",
            20 to "Beacon",
            50 to "Antenna",
            100 to "Receiver",
            200 to "Node",
            350 to "Mesh",
            550 to "Fleet",
            800 to "Mostly Harmless",
            1200 to "Deep Thought",
        )

        const val RADIO_HUNT = "Radio hunt"
        const val COUNTING = "Counting"

        fun levelFor(points: Float): Level {
            val index = LEVELS.indexOfLast { points >= it.first }.coerceAtLeast(0)
            return levelAt(index)
        }

        private fun levelAt(index: Int): Level {
            val (floor, title) = LEVELS[index]
            return Level(number = index + 1, title = title, floor = floor, nextAt = LEVELS.getOrNull(index + 1)?.first)
        }

        fun from(stats: ProfileStatsDto): Progress {
            val lifetime = stats.pointsTotal
            val level = levelFor(lifetime)
            val next = if (level.nextAt == null) null else levelAt(level.number)
            return Progress(
                lifetimePoints = lifetime,
                pointsShown = stats.pointsAvailable ?: lifetime,
                level = level,
                nextLevel = next,
                badges = badges(stats),
            )
        }

        fun badges(stats: ProfileStatsDto): List<Badge> {
            val done = stats.history.filter { it.completedAt != null }.map { it.quest }.toSet()
            val c = stats.contribution
            return listOf(
                Badge("first_quest", "First signal", "Finish any quest", stats.questsCompleted >= 1),
                Badge("radio_hunt", "Hunter", "Finish Radio hunt", RADIO_HUNT in done),
                Badge("counting", "Headcount", "Finish Counting", COUNTING in done),
                Badge("answer", "The Answer", "Reach 42 points", stats.pointsTotal >= 42f),
                Badge("regular", "Regular", "Finish 5 quests", stats.questsCompleted >= 5),
                Badge("statue", "Statue", "Stand still for one measurement", c.dwells >= 1),
                Badge("surveyor", "Surveyor", "Stand at 10 different points", c.distinctPoints >= 10),
                Badge("patience", "Patience", "Stand still for 30 minutes in total", c.dwellSeconds >= 1800),
            )
        }
    }
}
