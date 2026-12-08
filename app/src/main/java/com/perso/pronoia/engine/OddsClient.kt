package com.perso.pronoia.engine

import com.perso.pronoia.data.League
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * Un pari possible issu des cotes réelles des bookmakers.
 * marketProb = probabilité "juste" du marché (marge du bookmaker retirée),
 * pondérée vers Pinnacle (bookmaker "sharp", référence des parieurs pros) quand il est présent.
 */
data class Candidate(
    val id: String,
    val sport: String,
    val league: String,
    val match: String,
    val kickoff: String,
    val market: String,
    val selection: String,
    val bestOdds: Double,
    val bestBook: String,
    val marketProb: Double,
    val books: Int,
    val sharp: Boolean,
) {
    val ev get() = marketProb * bestOdds - 1
    fun describe() = "$id | $league | $match | coup d'envoi $kickoff UTC | $market : $selection | " +
        "meilleure cote ${"%.2f".format(bestOdds)} ($bestBook) | proba marché ${"%.0f".format(marketProb * 100)} %" +
        (if (sharp) " (Pinnacle inclus)" else "") + " | $books bookmakers"
}

/** Client The Odds API (offre gratuite : 500 crédits/mois ; 1 ligue × 2 marchés = 2 crédits). */
class OddsClient(private val http: OkHttpClient, private val apiKey: String) {
    var remaining: String? = null
        private set

    fun fetchCandidates(leagues: List<League>, lookaheadHours: Int): List<Candidate> {
        val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val to = now.plus(lookaheadHours.toLong(), ChronoUnit.HOURS)
        val all = mutableListOf<Candidate>()
        var counter = 0
        val errors = mutableListOf<String>()
        for (league in leagues) {
            val markets = "h2h,totals"
            val url = "https://api.the-odds-api.com/v4/sports/${league.key}/odds".toHttpUrl().newBuilder()
                .addQueryParameter("apiKey", apiKey)
                .addQueryParameter("regions", "eu")
                .addQueryParameter("markets", markets)
                .addQueryParameter("oddsFormat", "decimal")
                .addQueryParameter("commenceTimeFrom", now.toString())
                .addQueryParameter("commenceTimeTo", to.toString())
                .build()
            http.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                resp.header("x-requests-remaining")?.let { remaining = it }
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    if (resp.code == 401) throw IllegalStateException("Clé The Odds API invalide ou quota épuisé (${resp.code}).")
                    errors += "${league.label}: HTTP ${resp.code}"
                    return@use
                }
                val events = JSONArray(body)
                for (i in 0 until events.length()) {
                    val ev = events.getJSONObject(i)
                    for (c in candidatesFor(ev, league)) {
                        counter++
                        all += c.copy(id = "C$counter")
                    }
                }
            }
        }
        if (all.isEmpty() && errors.isNotEmpty()) throw IllegalStateException("Erreurs The Odds API : ${errors.joinToString()}")
        return select(all)
    }

    private fun candidatesFor(ev: JSONObject, league: League): List<Candidate> {
        val home = ev.optString("home_team")
        val away = ev.optString("away_team")
        val match = "$home vs $away"
        val kickoff = ev.optString("commence_time")
        val books = ev.optJSONArray("bookmakers") ?: return emptyList()

        // marketKey|selection -> liste de (bookmaker, cote, proba normalisée)
        data class Quote(val book: String, val bookKey: String, val price: Double, val fair: Double)
        val quotes = mutableMapOf<Pair<String, String>, MutableList<Quote>>()

        // Ligne de total la plus courante (ex. 2.5 en foot, 224.5 en NBA)
        val pointCounts = mutableMapOf<Double, Int>()
        for (b in 0 until books.length()) {
            val markets = books.getJSONObject(b).optJSONArray("markets") ?: continue
            for (m in 0 until markets.length()) {
                val mk = markets.getJSONObject(m)
                if (mk.optString("key") != "totals") continue
                val outs = mk.optJSONArray("outcomes") ?: continue
                if (outs.length() > 0) {
                    val pt = outs.getJSONObject(0).optDouble("point", Double.NaN)
                    if (!pt.isNaN()) pointCounts[pt] = (pointCounts[pt] ?: 0) + 1
                }
            }
        }
        val mainPoint = pointCounts.maxByOrNull { it.value }?.key

        for (b in 0 until books.length()) {
            val book = books.getJSONObject(b)
            val bookTitle = book.optString("title")
            val bookKey = book.optString("key")
            val markets = book.optJSONArray("markets") ?: continue
            for (m in 0 until markets.length()) {
                val mk = markets.getJSONObject(m)
                val key = mk.optString("key")
                val outs = mk.optJSONArray("outcomes") ?: continue
                val list = (0 until outs.length()).map { outs.getJSONObject(it) }
                if (key == "totals" && list.any { it.optDouble("point", Double.NaN) != mainPoint }) continue
                val prices = list.map { it.optDouble("price", 0.0) }
                if (prices.any { it <= 1.0 }) continue
                val overround = prices.sumOf { 1 / it }
                list.forEachIndexed { idx, o ->
                    val (marketLabel, sel) = when (key) {
                        "h2h" -> (if (league.sport == "football") "1N2" else "Vainqueur du match") to
                            when (o.optString("name")) { "Draw" -> "Match nul"; else -> o.optString("name") }
                        "totals" -> "Total points/buts $mainPoint" to
                            (if (o.optString("name") == "Over") "Plus de $mainPoint" else "Moins de $mainPoint")
                        else -> return@forEachIndexed
                    }
                    quotes.getOrPut(marketLabel to sel) { mutableListOf() } +=
                        Quote(bookTitle, bookKey, prices[idx], (1 / prices[idx]) / overround)
                }
            }
        }

        return quotes.mapNotNull { (k, qs) ->
            if (qs.size < 3) return@mapNotNull null
            val pinnacle = qs.firstOrNull { it.bookKey == "pinnacle" }
            val avg = qs.map { it.fair }.average()
            val prob = if (pinnacle != null) 0.6 * pinnacle.fair + 0.4 * avg else avg
            val best = qs.maxBy { it.price }
            Candidate(
                id = "", sport = league.sport, league = league.label, match = match, kickoff = kickoff,
                market = k.first, selection = k.second, bestOdds = best.price, bestBook = best.book,
                marketProb = prob, books = qs.size, sharp = pinnacle != null,
            )
        }
    }

    /**
     * Garde les candidats intéressants : favoris solides, cotes moyennes (1.60-2.80) où l'analyse
     * peut faire la différence, et grosses cotes à valeur potentielle.
     */
    private fun select(all: List<Candidate>): List<Candidate> {
        val safe = all.filter { it.marketProb >= 0.55 && it.bestOdds >= 1.07 }
            .sortedByDescending { it.marketProb }.take(15)
        // Cote ~2 : jamais sélectionnée avant. Les meilleurs prix d'abord (espérance marché la moins mauvaise).
        val mid = all.filter { it.bestOdds in 1.60..2.80 && it.marketProb >= 0.33 && it.ev >= -0.04 }
            .sortedByDescending { it.ev }.take(15)
        val big = all.filter { it.bestOdds > 2.8 && it.marketProb >= 0.27 && it.ev >= -0.03 }
            .sortedByDescending { it.ev }.take(6)
        return (safe + mid + big).distinctBy { it.id }
    }
}
