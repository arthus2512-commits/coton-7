package com.perso.pronoia.data

import org.json.JSONArray
import org.json.JSONObject

/** Catégories de conseils, de la plus sûre à la plus risquée. */
enum class Category(val label: String, val emoji: String, val description: String) {
    SUPREME("Confiance suprême", "👑", "Très rare. Analyse ≥ 85 %, marché ≥ 80 %, données solides, aucun signal d'alerte."),
    CONFIANCE("Confiance", "🟢", "Probabilité retenue (analyse + marché) ≥ 72 %, pas d'alerte."),
    SEMI("Semi-confiance", "🟡", "Probabilité retenue (analyse + marché) ≥ 58 %."),
    COMBINE("Combiné sécurisé", "🔗", "2-3 paris Confiance de matchs différents, proba combinée ≥ 65 %."),
    VALUE("Value bet", "💎", "Cote supérieure à la vraie probabilité estimée (espérance ≥ +5 %)."),
    PORC("Cote de porc", "🐷", "Cote ≥ 3.00 avec ≥ 30 % de chances et espérance positive.");

    companion object {
        fun from(name: String?) = entries.firstOrNull { it.name == name }
    }
}

enum class Outcome(val label: String) { PENDING("En attente"), WON("Gagné"), LOST("Perdu"), VOID("Annulé") }

data class Pick(
    val id: String,
    val category: Category,
    val sport: String,
    val league: String,
    val match: String,
    val kickoff: String,
    val market: String,
    val selection: String,
    val odds: Double,
    val bookmaker: String,
    val marketProb: Double?,
    val aiProb: Double,
    val safeProb: Double,
    val ev: Double,
    val dataQuality: String,
    val reasoning: String,
    val proOpinion: String,
    val keyFactors: List<String>,
    val risks: List<String>,
    val sources: List<String>,
    val outcome: Outcome = Outcome.PENDING,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("category", category.name); put("sport", sport); put("league", league)
        put("match", match); put("kickoff", kickoff); put("market", market); put("selection", selection)
        put("odds", odds); put("bookmaker", bookmaker); put("marketProb", marketProb ?: JSONObject.NULL)
        put("aiProb", aiProb); put("safeProb", safeProb); put("ev", ev); put("dataQuality", dataQuality)
        put("reasoning", reasoning); put("proOpinion", proOpinion)
        put("keyFactors", JSONArray(keyFactors)); put("risks", JSONArray(risks)); put("sources", JSONArray(sources))
        put("outcome", outcome.name)
    }

    companion object {
        fun fromJson(o: JSONObject) = Pick(
            id = o.optString("id"),
            category = Category.from(o.optString("category")) ?: Category.SEMI,
            sport = o.optString("sport"), league = o.optString("league"), match = o.optString("match"),
            kickoff = o.optString("kickoff"), market = o.optString("market"), selection = o.optString("selection"),
            odds = o.optDouble("odds", 0.0), bookmaker = o.optString("bookmaker"),
            marketProb = if (o.isNull("marketProb")) null else o.optDouble("marketProb"),
            aiProb = o.optDouble("aiProb", 0.0), safeProb = o.optDouble("safeProb", 0.0), ev = o.optDouble("ev", 0.0),
            dataQuality = o.optString("dataQuality"), reasoning = o.optString("reasoning"),
            proOpinion = o.optString("proOpinion"),
            keyFactors = o.optJSONArray("keyFactors").toStringList(),
            risks = o.optJSONArray("risks").toStringList(),
            sources = o.optJSONArray("sources").toStringList(),
            outcome = runCatching { Outcome.valueOf(o.optString("outcome")) }.getOrDefault(Outcome.PENDING),
        )
    }
}

data class AnalysisRun(
    val id: String,
    val timestamp: Long,
    val trigger: String,
    val summary: String,
    val picks: List<Pick>,
    val costUsd: Double,
    val searches: Long,
    val candidatesCount: Int,
    val oddsRemaining: String?,
    val error: String?,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("timestamp", timestamp); put("trigger", trigger); put("summary", summary)
        put("picks", JSONArray().apply { picks.forEach { put(it.toJson()) } })
        put("costUsd", costUsd); put("searches", searches); put("candidatesCount", candidatesCount)
        put("oddsRemaining", oddsRemaining ?: JSONObject.NULL); put("error", error ?: JSONObject.NULL)
    }

    companion object {
        fun fromJson(o: JSONObject) = AnalysisRun(
            id = o.optString("id"), timestamp = o.optLong("timestamp"), trigger = o.optString("trigger"),
            summary = o.optString("summary"),
            picks = (o.optJSONArray("picks") ?: JSONArray()).let { a -> (0 until a.length()).map { Pick.fromJson(a.getJSONObject(it)) } },
            costUsd = o.optDouble("costUsd", 0.0), searches = o.optLong("searches"),
            candidatesCount = o.optInt("candidatesCount"),
            oddsRemaining = if (o.isNull("oddsRemaining")) null else o.optString("oddsRemaining"),
            error = if (o.isNull("error")) null else o.optString("error"),
        )
    }
}

fun JSONArray?.toStringList(): List<String> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
