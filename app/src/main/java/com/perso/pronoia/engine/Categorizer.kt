package com.perso.pronoia.engine

import com.perso.pronoia.data.Category
import com.perso.pronoia.data.Pick
import com.perso.pronoia.data.toStringList
import org.json.JSONObject
import java.util.UUID

/**
 * Transforme les propositions de l'IA en conseils classés.
 *
 * - Proba retenue = mélange de l'analyse IA (critères qu'elle juge pertinents) et du marché,
 *   pondéré par la qualité des données trouvées (high : 70 % IA, medium : 50 %, low : rejeté).
 * - Value / cote de porc : on exige une espérance de gain positive avec cette proba.
 * - Les cotes viennent des bookmakers (The Odds API) quand elles existent, jamais de l'IA.
 * - Une catégorie peut rester vide : c'est voulu.
 */
class Categorizer(prudent: Boolean) {
    private val bump = if (prudent) 0.03 else 0.0
    private val tSupreme = 0.85 + bump
    private val tConfiance = 0.72 + bump
    private val tSemi = 0.58 + bump

    /** Nombre de propositions de l'IA et motifs de rejet, pour expliquer un résultat vide. */
    var proposed = 0
        private set
    val rejected = linkedMapOf<String, Int>()
    private fun reject(reason: String) { rejected[reason] = (rejected[reason] ?: 0) + 1 }

    fun diagnostic(): String =
        if (proposed == 0) "L'IA n'a proposé aucun pari."
        else "L'IA a proposé $proposed pari(s)" +
            (if (rejected.isEmpty()) "." else ", écartés : " + rejected.entries.joinToString { "${it.value} ${it.key}" } + ".")

    fun categorize(ai: JSONObject, candidates: List<Candidate>): List<Pick> {
        val byId = candidates.associateBy { it.id }
        val arr = ai.optJSONArray("picks") ?: return emptyList()
        val picks = mutableListOf<Pick>()
        proposed = arr.length()

        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            // Tolère "C3", "c3" ou 3
            val rawId = o.opt("candidateId")?.toString()?.trim()?.uppercase()
                ?.let { if (it.isNotEmpty() && it.all(Char::isDigit)) "C$it" else it }
            val cand = rawId?.takeIf { it.isNotBlank() && it != "NULL" }?.let { byId[it] }
            if (candidates.isNotEmpty() && cand == null) { reject("hors liste"); continue }

            val aiProb = o.optDouble("probability", Double.NaN).let { if (it > 1) it / 100 else it }
            if (aiProb.isNaN() || aiProb <= 0 || aiProb >= 1) { reject("proba invalide"); continue }

            val odds = cand?.bestOdds ?: o.optDouble("odds", 0.0)
            if (odds <= 1.01) { reject("cote invalide"); continue }
            // Sans cotes réelles : proba implicite de la cote, marge bookmaker (~5 %) retirée.
            val marketProb = cand?.marketProb ?: ((1 / odds) / 1.05)
            val quality = o.optString("dataQuality", "low").lowercase()
            val redFlags = o.optJSONArray("redFlags").toStringList()

            // Proba retenue = mélange analyse IA (critères choisis par l'IA selon le match) + marché.
            // Plus les données de l'IA sont vérifiées, plus son avis pèse : high 70 %, medium 50 %.
            // Données "low" : on ne garde que le marché (et le pari ne peut pas être conseillé).
            val aiWeight = when (quality) { "high" -> 0.7; "medium" -> 0.5; else -> 0.0 }
            val prob = aiWeight * aiProb + (1 - aiWeight) * marketProb
            val ev = prob * odds - 1

            val category = when {
                quality == "low" -> null
                cand != null && prob >= tSupreme && aiProb >= tSupreme && marketProb >= 0.80 &&
                    quality == "high" && redFlags.isEmpty() -> Category.SUPREME
                prob >= tConfiance && redFlags.isEmpty() -> Category.CONFIANCE
                prob >= tSemi -> Category.SEMI
                odds >= 3.0 && prob >= 0.30 && ev >= 0.05 -> Category.PORC
                odds < 3.0 && prob >= 0.40 && ev >= 0.05 -> Category.VALUE
                else -> null
            }
            if (category == null) {
                reject(if (quality == "low") "données « low » (non vérifiées)" else "proba/espérance sous les seuils")
                continue
            }

            picks += Pick(
                id = UUID.randomUUID().toString(),
                category = category,
                sport = cand?.sport ?: o.optString("sport"),
                league = cand?.league ?: o.optString("league"),
                match = cand?.match ?: o.optString("match"),
                kickoff = cand?.kickoff ?: o.optString("kickoff"),
                market = cand?.market ?: o.optString("market"),
                selection = cand?.selection ?: o.optString("selection"),
                odds = odds,
                bookmaker = cand?.bestBook ?: o.optString("bookmaker"),
                marketProb = cand?.marketProb,
                aiProb = aiProb,
                safeProb = prob,
                ev = ev,
                dataQuality = quality,
                reasoning = o.optString("reasoning"),
                proOpinion = o.optString("proOpinion"),
                keyFactors = o.optJSONArray("keyFactors").toStringList(),
                risks = redFlags,
                sources = o.optJSONArray("sources").toStringList(),
            )
        }

        // Un seul pari par match et par catégorie "sûre", et des quotas pour rester sélectif.
        val limits = mapOf(Category.SUPREME to 1, Category.CONFIANCE to 3, Category.SEMI to 4, Category.VALUE to 3, Category.PORC to 2)
        val kept = picks
            .sortedWith(compareBy<Pick> { it.category.ordinal }.thenByDescending { it.safeProb })
            .distinctBy { it.match + it.category.name }
            .groupBy { it.category }
            .flatMap { (cat, list) ->
                val sorted = if (cat == Category.VALUE || cat == Category.PORC) list.sortedByDescending { it.ev } else list
                sorted.take(limits[cat] ?: 3)
            }
            .toMutableList()

        buildCombo(kept)?.let { kept += it }
        return kept.sortedBy { it.category.ordinal }
    }

    /** Combiné de 2-3 paris sûrs sur des matchs différents, si la proba combinée reste ≥ 65 %. */
    private fun buildCombo(picks: List<Pick>): Pick? {
        val legs = picks.filter { it.category == Category.SUPREME || it.category == Category.CONFIANCE }
            .distinctBy { it.match }
            .sortedByDescending { it.safeProb }
        for (n in minOf(3, legs.size) downTo 2) {
            val chosen = legs.take(n)
            val p = chosen.fold(1.0) { acc, l -> acc * l.safeProb }
            val odds = chosen.fold(1.0) { acc, l -> acc * l.odds }
            if (p >= 0.65 && odds >= 1.5) {
                return Pick(
                    id = UUID.randomUUID().toString(),
                    category = Category.COMBINE,
                    sport = chosen.map { it.sport }.distinct().joinToString(" + "),
                    league = chosen.map { it.league }.distinct().joinToString(" / "),
                    match = "Combiné de $n matchs",
                    kickoff = chosen.minOf { it.kickoff },
                    market = "Combiné",
                    selection = chosen.joinToString("\n") { "• ${it.match} → ${it.selection} (${"%.2f".format(it.odds)})" },
                    odds = odds,
                    bookmaker = "Selon tes bookmakers",
                    marketProb = null,
                    aiProb = p,
                    safeProb = p,
                    ev = p * odds - 1,
                    dataQuality = "medium",
                    reasoning = "Assemblage des paris Confiance les plus solides de matchs différents. " +
                        "Un seul pari perdant fait perdre le combiné : la probabilité affichée est le produit des probabilités prudentes.",
                    proOpinion = "",
                    keyFactors = emptyList(),
                    risks = listOf("Risque cumulé : chaque match doit passer."),
                    sources = emptyList(),
                )
            }
        }
        return null
    }
}
