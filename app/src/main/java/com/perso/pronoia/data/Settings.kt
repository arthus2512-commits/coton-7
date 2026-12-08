package com.perso.pronoia.data

import android.content.Context

/** Ligues disponibles via The Odds API (clé = sport_key de l'API). */
data class League(val key: String, val label: String, val sport: String)

val ALL_LEAGUES = listOf(
    League("soccer_france_ligue_one", "Ligue 1", "football"),
    League("soccer_epl", "Premier League", "football"),
    League("soccer_spain_la_liga", "La Liga", "football"),
    League("soccer_italy_serie_a", "Serie A", "football"),
    League("soccer_germany_bundesliga", "Bundesliga", "football"),
    League("soccer_uefa_champs_league", "Ligue des champions", "football"),
    League("soccer_uefa_europa_league", "Ligue Europa", "football"),
    League("soccer_france_ligue_two", "Ligue 2", "football"),
    League("basketball_nba", "NBA", "basket"),
    League("basketball_euroleague", "Euroleague", "basket"),
)

data class ModelOption(val id: String, val label: String, val inPerM: Double, val outPerM: Double)

val MODELS = listOf(
    ModelOption("claude-haiku-5-5", "Haiku 5.5 — très économique (~0,05 $/analyse)", 0.10, 0.50),
    ModelOption("claude-sonnet-5-5", "Sonnet 5.5 — équilibré, recommandé (~0,15 $/analyse)", 2.0, 10.0),
    ModelOption("claude-opus-5-5", "Opus 5.5 — le plus fin, plus cher (~0,30 $/analyse)", 4.0, 20.0),
)

class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var anthropicKey: String
        get() = p.getString("anthropicKey", "") ?: ""
        set(v) = p.edit().putString("anthropicKey", v.trim()).apply()

    var oddsKey: String
        get() = p.getString("oddsKey", "") ?: ""
        set(v) = p.edit().putString("oddsKey", v.trim()).apply()

    var model: String
        get() = p.getString("model", "claude-sonnet-5-5") ?: "claude-sonnet-5-5"
        set(v) = p.edit().putString("model", v).apply()

    var autoEnabled: Boolean
        get() = p.getBoolean("autoEnabled", true)
        set(v) = p.edit().putBoolean("autoEnabled", v).apply()

    /** Intervalle entre deux recherches automatiques, en heures. */
    var intervalHours: Int
        get() = p.getInt("intervalHours", 48)
        set(v) = p.edit().putInt("intervalHours", v.coerceIn(6, 168)).apply()

    /** Fenêtre de matchs analysés (heures à venir). */
    var lookaheadHours: Int
        get() = p.getInt("lookaheadHours", 48)
        set(v) = p.edit().putInt("lookaheadHours", v.coerceIn(12, 120)).apply()

    var leagues: Set<String>
        get() = p.getStringSet("leagues", null) ?: setOf(
            "soccer_france_ligue_one", "soccer_epl", "soccer_spain_la_liga", "soccer_italy_serie_a",
            "soccer_germany_bundesliga", "soccer_uefa_champs_league", "basketball_nba",
        )
        set(v) = p.edit().putStringSet("leagues", v).apply()

    var maxSearches: Int
        get() = p.getInt("maxSearches", 5)
        set(v) = p.edit().putInt("maxSearches", v.coerceIn(2, 20)).apply()

    /** Mode prudent : relève tous les seuils de 3 points. */
    var prudent: Boolean
        get() = p.getBoolean("prudent", true)
        set(v) = p.edit().putBoolean("prudent", v).apply()

    var notifications: Boolean
        get() = p.getBoolean("notifications", true)
        set(v) = p.edit().putBoolean("notifications", v).apply()

    /** Budget mensuel max en $ : au-delà, l'analyse auto est sautée. 0 = pas de limite. */
    var monthlyBudgetUsd: Double
        get() = p.getFloat("monthlyBudgetUsd", 4.0f).toDouble()
        set(v) = p.edit().putFloat("monthlyBudgetUsd", v.toFloat()).apply()

    var totalSpentUsd: Double
        get() = p.getFloat("totalSpentUsd", 0f).toDouble()
        set(v) = p.edit().putFloat("totalSpentUsd", v.toFloat()).apply()

    /** Dépense du mois en cours, clé "yyyy-MM". */
    fun spentThisMonth(month: String): Double =
        if (p.getString("spentMonth", "") == month) p.getFloat("spentMonthUsd", 0f).toDouble() else 0.0

    fun addSpend(month: String, usd: Double) {
        val current = spentThisMonth(month)
        p.edit()
            .putString("spentMonth", month)
            .putFloat("spentMonthUsd", (current + usd).toFloat())
            .putFloat("totalSpentUsd", (totalSpentUsd + usd).toFloat())
            .apply()
    }

    fun resetSpend() = p.edit().putFloat("totalSpentUsd", 0f).putFloat("spentMonthUsd", 0f).apply()

    fun modelOption(): ModelOption = MODELS.firstOrNull { it.id == model } ?: MODELS[1]
}
