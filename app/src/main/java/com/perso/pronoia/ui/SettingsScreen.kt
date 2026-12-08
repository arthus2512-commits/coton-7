package com.perso.pronoia.ui

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.perso.pronoia.data.ALL_LEAGUES
import com.perso.pronoia.data.MODELS
import com.perso.pronoia.data.Repository
import com.perso.pronoia.data.Settings
import com.perso.pronoia.work.Scheduler
import kotlin.math.roundToInt

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val s = remember { Settings(ctx) }

    var anthropicKey by remember { mutableStateOf(s.anthropicKey) }
    var oddsKey by remember { mutableStateOf(s.oddsKey) }
    var model by remember { mutableStateOf(s.model) }
    var auto by remember { mutableStateOf(s.autoEnabled) }
    var interval by remember { mutableFloatStateOf(s.intervalHours.toFloat()) }
    var lookahead by remember { mutableFloatStateOf(s.lookaheadHours.toFloat()) }
    var leagues by remember { mutableStateOf(s.leagues) }
    var searches by remember { mutableFloatStateOf(s.maxSearches.toFloat()) }
    var prudent by remember { mutableStateOf(s.prudent) }
    var notifs by remember { mutableStateOf(s.notifications) }
    var budget by remember { mutableStateOf(if (s.monthlyBudgetUsd > 0) "%.2f".format(s.monthlyBudgetUsd).replace(',', '.') else "0") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Réglages", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Section("Clés API")
        OutlinedTextField(
            anthropicKey, { anthropicKey = it }, label = { Text("Clé API Anthropic (sk-ant-…)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            oddsKey, { oddsKey = it }, label = { Text("Clé The Odds API (gratuite, recommandée)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
        )
        Hint("Sans clé The Odds API, l'IA cherche aussi les cotes elle-même : moins fiable et la catégorie Confiance suprême est désactivée.")

        Section("Recherche automatique")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Activer la recherche automatique", Modifier.weight(1f))
            Switch(auto, { auto = it })
        }
        if (auto) {
            Text("Toutes les ${interval.roundToInt()} h")
            Slider(interval, { interval = (it / 6).roundToInt() * 6f }, valueRange = 6f..168f, steps = 26)
        }
        Text("Matchs analysés : les ${lookahead.roundToInt()} prochaines heures")
        Slider(lookahead, { lookahead = (it / 12).roundToInt() * 12f }, valueRange = 12f..120f, steps = 8)

        Section("Compétitions")
        ALL_LEAGUES.forEach { l ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(l.key in leagues, { checked -> leagues = if (checked) leagues + l.key else leagues - l.key })
                Text("${if (l.sport == "basket") "🏀" else "⚽"} ${l.label}")
            }
        }
        Hint("Chaque compétition coûte 2 crédits The Odds API par analyse (500 gratuits/mois).")

        Section("IA")
        MODELS.forEach { m ->
            Row(
                Modifier.fillMaxWidth().selectable(selected = model == m.id, onClick = { model = m.id }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(model == m.id, { model = m.id })
                Text(m.label, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text("Recherches web max par analyse : ${searches.roundToInt()} (0,01 $ chacune)")
        Slider(searches, { searches = it.roundToInt().toFloat() }, valueRange = 2f..20f, steps = 17)
        OutlinedTextField(
            budget, { budget = it }, label = { Text("Budget IA mensuel max en $ (0 = illimité)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Hint("Si le budget du mois est atteint, les analyses automatiques sont sautées (le bouton manuel reste actif).")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Mode prudent")
                Hint("Relève tous les seuils de 3 points : moins de paris, plus sûrs.")
            }
            Switch(prudent, { prudent = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Notifications de nouveaux pronos", Modifier.weight(1f))
            Switch(notifs, { notifs = it })
        }

        Button(
            onClick = {
                val intervalChanged = s.intervalHours != interval.roundToInt() || s.autoEnabled != auto
                s.anthropicKey = anthropicKey
                s.oddsKey = oddsKey
                s.model = model
                s.autoEnabled = auto
                s.intervalHours = interval.roundToInt()
                s.lookaheadHours = lookahead.roundToInt()
                s.leagues = leagues
                s.maxSearches = searches.roundToInt()
                s.prudent = prudent
                s.notifications = notifs
                s.monthlyBudgetUsd = budget.replace(',', '.').toDoubleOrNull() ?: 0.0
                Scheduler.apply(ctx, resetTimer = intervalChanged)
                Toast.makeText(ctx, "Réglages enregistrés", Toast.LENGTH_SHORT).show()
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Enregistrer") }

        Section("Données")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { s.resetSpend(); Toast.makeText(ctx, "Compteur remis à zéro", Toast.LENGTH_SHORT).show() }) {
                Text("RAZ dépense")
            }
            OutlinedButton(onClick = { Repository.clear(ctx) }) { Text("Vider l'historique") }
        }
        Disclaimer()
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
