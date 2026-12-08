package com.perso.pronoia.engine

import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.WebSearchTool20250305
import com.anthropic.models.messages.WebSearchTool20260209
import com.perso.pronoia.data.ModelOption
import org.json.JSONObject
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Résultat brut de l'analyse IA. */
data class AiResult(
    val json: JSONObject,
    val costUsd: Double,
    val searches: Long,
    /** Bilan des recherches web quand certaines ont échoué (null si tout va bien). */
    val searchReport: String? = null,
)

/**
 * Analyste : Claude + recherche web (blessures, compos, forme, stats, H2H, avis de pronostiqueurs).
 * Il ne fait que proposer des probabilités ; la catégorie est décidée ensuite par des règles strictes
 * dans [Categorizer], pour ne jamais surévaluer un pari.
 */
class ClaudeAnalyst(private val apiKey: String, private val model: ModelOption, private val maxSearches: Int) {

    /** Minimum de recherches exigé (≈ 60 % du max, au moins 2) : 3 pour 5, 5 pour 8. */
    private val minSearches = Math.round(maxSearches * 0.6).toInt().coerceIn(2, maxSearches)

    fun analyze(candidates: List<Candidate>, lookaheadHours: Int, leaguesLabel: String): AiResult {
        val client = AnthropicOkHttpClient.builder()
            .apiKey(apiKey)
            .timeout(Duration.ofMinutes(9))
            .build()

        val now = ZonedDateTime.now(ZoneId.of("Europe/Paris")).format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy HH:mm"))
        val userPrompt = buildString {
            appendLine("Date/heure actuelle (Paris) : $now.")
            if (candidates.isNotEmpty()) {
                appendLine("Voici les paris candidats pour les $lookaheadHours prochaines heures, avec les VRAIES cotes actuelles des bookmakers :")
                candidates.forEach { appendLine(it.describe()) }
                appendLine()
                appendLine("Analyse en priorité les candidats les plus prometteurs (pas besoin de tous les chercher). " +
                    "Utilise le champ candidateId pour chaque pick. Ne propose que des paris de cette liste. " +
                    "Renvoie 6 à 12 picks avec ta probabilité : l'appli fait le tri elle-même.")
            } else {
                appendLine("Aucune cote fournie (pas de clé The Odds API). Trouve toi-même via la recherche web les matchs des " +
                    "$lookaheadHours prochaines heures dans : $leaguesLabel, ainsi que des cotes actuelles réalistes " +
                    "(indique le bookmaker). candidateId = null.")
            }
            appendLine()
            appendLine("ÉTAPE 1 (obligatoire) : fais AU MOINS $minSearches recherches web distinctes (budget : $maxSearches) " +
                "AVANT d'écrire le JSON, sur ce que tu juges pertinent pour les matchs les plus prometteurs " +
                "(une recherche peut couvrir une compétition entière ou un gros match). " +
                "Requêtes COURTES et simples (3 à 8 mots), UNE recherche à la fois. " +
                "Si une recherche échoue ou ne donne rien, reformule-la plus simplement.")
            appendLine("ÉTAPE 2 : seulement ensuite, termine par le JSON demandé. Une réponse sans recherche est inutilisable.")
        }

        val builder = MessageCreateParams.builder()
            .model(model.id)
            .maxTokens(16000L)
            .system(SYSTEM_PROMPT)
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.MEDIUM).build())
            .addUserMessage(userPrompt)

        // Marge de 2 recherches au-delà du budget annoncé à l'IA, pour pouvoir reformuler une recherche qui a échoué.
        val toolMaxUses = (maxSearches + 2).toLong()
        if (model.id.contains("haiku")) {
            builder.addTool(WebSearchTool20250305.builder().maxUses(toolMaxUses).build())
        } else {
            builder.addTool(WebSearchTool20260209.builder().maxUses(toolMaxUses).build())
        }

        var inTok = 0L
        var outTok = 0L
        var searches = 0L
        var okSearches = 0
        val searchErrors = linkedMapOf<String, Int>()
        val errorCodeRegex = Regex("(?i)error_?code\\W{1,3}([a-z_]+)")
        var last: Message? = null
        var rounds = 0
        var nudged = false
        val allText = StringBuilder()
        try {
            while (true) {
                val response = client.messages().create(builder.build())
                last = response
                // Avec la recherche web, la réponse est découpée en plusieurs blocs de texte (autour des citations) :
                // on les recolle SANS séparateur, sinon un "\n" ajouté au milieu d'une chaîne casse le JSON.
                allText.append(response.content().mapNotNull { b -> b.text().map { it.text() }.orElse(null) }.joinToString(""))
                allText.append("\n")
                // Bilan de chaque recherche : réussie, vide, ou en erreur (avec le code renvoyé par l'API).
                response.content().forEach { b ->
                    val r = b.webSearchToolResult().orElse(null) ?: return@forEach
                    val s = r.toString()
                    val code = errorCodeRegex.find(s)?.groupValues?.get(1)?.lowercase()
                    when {
                        code != null -> searchErrors[code] = (searchErrors[code] ?: 0) + 1
                        !s.contains("url", ignoreCase = true) -> searchErrors["aucun résultat"] = (searchErrors["aucun résultat"] ?: 0) + 1
                        else -> okSearches++
                    }
                }
                val u = response.usage()
                inTok += u.inputTokens() + (u.cacheCreationInputTokens().orElse(0L)) + (u.cacheReadInputTokens().orElse(0L))
                outTok += u.outputTokens()
                searches += u.serverToolUse().map { it.webSearchRequests() }.orElse(0L)
                rounds++
                val stop = response.stopReason().orElse(null)
                // La recherche web peut mettre le tour en pause : on relance avec la réponse partielle.
                if (stop == StopReason.PAUSE_TURN && rounds < 6) {
                    builder.addMessage(response)
                    continue
                }
                // Filet de sécurité : pas assez de recherches web -> on relance une fois pour qu'elle les fasse.
                if (okSearches < minSearches && !nudged && stop == StopReason.END_TURN && rounds < 6) {
                    nudged = true
                    val missing = minSearches - okSearches
                    builder.addMessage(response)
                    builder.addUserMessage(
                        "Seulement $okSearches recherche(s) web ont donné des résultats, c'est insuffisant. Fais maintenant " +
                            "$missing recherche(s) supplémentaire(s), avec des requêtes COURTES et simples (3 à 8 mots), " +
                            "une à la fois, sur ce que tu juges pertinent pour les matchs que tu retiens. " +
                            "Puis renvoie le JSON complet mis à jour en tenant compte de ce que tu as trouvé."
                    )
                    continue
                }
                break
            }
        } catch (e: UnauthorizedException) {
            throw IllegalStateException("Clé API Anthropic invalide.")
        } catch (e: RateLimitException) {
            throw IllegalStateException("Limite de requêtes Anthropic atteinte, réessaie plus tard.")
        } catch (e: AnthropicServiceException) {
            throw IllegalStateException("Erreur API Anthropic (${e.statusCode()}) : ${e.message}")
        }

        val cost = inTok / 1e6 * model.inPerM + outTok / 1e6 * model.outPerM + searches * 0.01
        val response = last ?: throw IllegalStateException("Aucune réponse de l'IA.")

        if (response.stopReason().orElse(null) == StopReason.REFUSAL) {
            throw IllegalStateException("L'IA a refusé de répondre à cette requête.")
        }

        // On cherche le DERNIER JSON de tous les tours (après une relance, c'est la version mise à jour).
        val text = allText.toString()
        val json = extractJson(text) ?: throw IllegalStateException(
            if (response.stopReason().orElse(null) == StopReason.MAX_TOKENS) "Réponse IA coupée (trop longue), relance l'analyse."
            else "Réponse IA illisible (pas de JSON). Fin : ${text.takeLast(200)}"
        )
        val report = if (searchErrors.isEmpty()) null else
            "Recherches web : $okSearches réussie(s), échecs : " +
                searchErrors.entries.joinToString { "${it.value}× ${it.key}" } + "."
        return AiResult(json, cost, searches, report)
    }

    private fun extractJson(text: String): JSONObject? {
        val fenced = Regex("```(?:json)?\\s*(\\{[\\s\\S]*?\\})\\s*```").findAll(text).lastOrNull()?.groupValues?.get(1)
        // Sans bloc ```json : on part de l'accolade qui précède le DERNIER "summary".
        val start = text.lastIndexOf("\"summary\"").let { if (it > 0) text.lastIndexOf('{', it) else text.indexOf('{') }
        val end = text.lastIndexOf('}')
        val raw = if (start >= 0 && end > start) text.substring(start, end + 1) else null
        for (c in listOfNotNull(fenced, raw)) {
            val parsed = runCatching { JSONObject(c) }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    companion object {
        val SYSTEM_PROMPT = """
Tu es un analyste de paris sportifs (football et basket) rigoureux et honnête. Aucun pari n'est jamais certain :
tes probabilités doivent être calibrées (si tu dis 80 %, ce type de pari doit passer 8 fois sur 10).

Ton rôle est d'ESTIMER, pas de trier : l'appli classe elle-même tes picks avec ses propres seuils (paris sûrs,
value bets...). Un favori solide dont la cote est « juste » reste un bon pari « Confiance » : tu n'as pas besoin
de trouver de la valeur contre la cote pour le proposer. Ne t'auto-censure pas ; exprime tes doutes via
probability, dataQuality et redFlags.

Méthode : tu DOIS utiliser l'outil de recherche web avant de conclure (le nombre minimum est donné dans la demande).
Fais des recherches larges qui couvrent plusieurs matchs, ne cherche que les matchs les plus prometteurs, et ne refais
pas une recherche déjà faite.

C'est TOI qui décides, match par match, ce qui est réellement pertinent. Il n'y a pas de critère imposé : pour un
match, ce sera peut-être les absences ; pour un autre l'enjeu, la fatigue, le style de jeu face à cet adversaire,
le contexte du club, ou rien de décisif (dans ce cas, ne retiens pas le pari). Quelques pistes possibles, ni
obligatoires ni exhaustives : absences et compos, dynamique, domicile/extérieur, confrontations, enjeu et motivation,
calendrier et rotation (NBA : back-to-back, repos), contexte (entraîneur, vestiaire, météo, terrain), avis de
pronostiqueurs sérieux, mouvements de cotes. Ne cite dans keyFactors que ce qui a vraiment pesé dans ta décision.

Ta probabilité :
- C'est TA probabilité, issue de ton analyse, pas une copie de la cote. Si tes recherches montrent qu'un pari coté
  2.00 a nettement plus de 50 % de chances, dis-le et justifie-le dans keyFactors.
- Le marché reste un repère sérieux : plus tu t'en écartes, plus il te faut d'éléments concrets et vérifiés
  (dataQuality "high"). Si tu ne trouves rien qui contredise la cote, reste proche du marché, mais PROPOSE quand
  même le pari s'il fait partie des plus probables.
- Ne te limite pas aux gros favoris : regarde aussi les cotes moyennes (1.60-2.80).

Règles strictes :
- N'invente JAMAIS une stat, une blessure ou une source. Si tu n'as pas pu vérifier, mets dataQuality = "low".
- redFlags : tout ce qui peut faire capoter le pari (rotation, météo, enjeu nul, info contradictoire, match amical...).
- Renvoie entre 6 et 12 picks : les paris les plus probables ET ceux où tu vois de la valeur, chacun avec ta
  probabilité honnête (même proche du marché). Liste vide seulement si aucun match n'est analysable.
- Un seul pick par match et par marché ; préfère les matchs que tes recherches ont couverts.
- Écris en français, de façon concise.

Termine OBLIGATOIREMENT ta réponse par un unique bloc ```json contenant exactement :
{
  "summary": "2-3 phrases sur le contexte global de la période",
  "picks": [
    {
      "candidateId": "C3 ou null",
      "sport": "football ou basket",
      "league": "...",
      "match": "Équipe A vs Équipe B",
      "kickoff": "date/heure ISO UTC",
      "market": "ex: 1N2, Vainqueur du match, Total buts 2.5, Handicap...",
      "selection": "ex: Victoire PSG",
      "odds": 1.45,
      "bookmaker": "...",
      "probability": 0.82,
      "dataQuality": "high | medium | low",
      "redFlags": ["..."],
      "keyFactors": ["les éléments qui ont vraiment pesé, chiffrés si possible"],
      "proOpinion": "ce que disent les pronostiqueurs/tipsters, ou 'non trouvé'",
      "reasoning": "3-4 phrases",
      "sources": ["https://..."]
    }
  ]
}
""".trimIndent()
    }
}
