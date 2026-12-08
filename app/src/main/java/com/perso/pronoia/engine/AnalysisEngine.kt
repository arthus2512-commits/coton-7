package com.perso.pronoia.engine

import android.content.Context
import com.perso.pronoia.data.ALL_LEAGUES
import com.perso.pronoia.data.AnalysisRun
import com.perso.pronoia.data.Settings
import okhttp3.OkHttpClient
import java.time.YearMonth
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Orchestration : cotes réelles -> recherche IA -> classement strict. */
class AnalysisEngine(private val context: Context) {

    fun run(trigger: String): AnalysisRun {
        val s = Settings(context)
        val month = YearMonth.now().toString()
        val base = AnalysisRun(
            id = UUID.randomUUID().toString(), timestamp = System.currentTimeMillis(), trigger = trigger,
            summary = "", picks = emptyList(), costUsd = 0.0, searches = 0, candidatesCount = 0,
            oddsRemaining = null, error = null,
        )
        if (s.anthropicKey.isBlank()) return base.copy(error = "Ajoute ta clé API Anthropic dans Paramètres.")
        if (trigger == "auto" && s.monthlyBudgetUsd > 0 && s.spentThisMonth(month) >= s.monthlyBudgetUsd) {
            return base.copy(error = "Budget mensuel atteint (${"%.2f".format(s.monthlyBudgetUsd)} $) : analyse auto sautée.")
        }

        val leagues = ALL_LEAGUES.filter { it.key in s.leagues }
        if (leagues.isEmpty()) return base.copy(error = "Aucune compétition sélectionnée dans Paramètres.")

        return try {
            var candidates = emptyList<Candidate>()
            var remaining: String? = null
            if (s.oddsKey.isNotBlank()) {
                val http = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()
                val odds = OddsClient(http, s.oddsKey)
                candidates = odds.fetchCandidates(leagues, s.lookaheadHours)
                remaining = odds.remaining
                if (candidates.isEmpty()) {
                    return base.copy(
                        summary = "Aucun match intéressant trouvé dans les ${s.lookaheadHours} prochaines heures pour tes compétitions.",
                        oddsRemaining = remaining,
                    )
                }
            }

            val ai = ClaudeAnalyst(s.anthropicKey, s.modelOption(), s.maxSearches)
                .analyze(candidates, s.lookaheadHours, leagues.joinToString { it.label })
            s.addSpend(month, ai.costUsd)

            val categorizer = Categorizer(s.prudent)
            val picks = categorizer.categorize(ai.json, candidates)
            val summary = listOfNotNull(
                ai.json.optString("summary"),
                if (picks.isEmpty()) categorizer.diagnostic() else null,
                ai.searchReport,
            ).filter { it.isNotBlank() }.joinToString("\n\n")
            base.copy(
                summary = summary,
                picks = picks,
                costUsd = ai.costUsd,
                searches = ai.searches,
                candidatesCount = candidates.size,
                oddsRemaining = remaining,
            )
        } catch (e: Exception) {
            base.copy(error = e.message ?: e.javaClass.simpleName)
        }
    }
}
