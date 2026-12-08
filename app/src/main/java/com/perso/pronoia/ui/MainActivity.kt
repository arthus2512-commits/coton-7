package com.perso.pronoia.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.perso.pronoia.data.*
import com.perso.pronoia.work.Scheduler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Green = Color(0xFF4ADE80)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Repository.load(this)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Green, onPrimary = Color(0xFF052E16),
                    background = Color(0xFF0F1115), surface = Color(0xFF0F1115),
                    surfaceVariant = Color(0xFF1B1F27), secondaryContainer = Color(0xFF14532D),
                )
            ) { AppRoot() }
        }
    }
}

private enum class Tab(val label: String) { HOME("Pronos"), HISTORY("Historique"), STATS("Bilan"), SETTINGS("Réglages") }

@Composable
private fun AppRoot() {
    var tab by remember { mutableStateOf(Tab.HOME) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = {
                            Icon(
                                when (t) {
                                    Tab.HOME -> Icons.Filled.SportsSoccer
                                    Tab.HISTORY -> Icons.Filled.History
                                    Tab.STATS -> Icons.Filled.BarChart
                                    Tab.SETTINGS -> Icons.Filled.Settings
                                }, null
                            )
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                Tab.HOME -> HomeScreen { tab = Tab.SETTINGS }
                Tab.HISTORY -> HistoryScreen()
                Tab.STATS -> StatsScreen()
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }
}

fun fmtDate(ms: Long): String = SimpleDateFormat("EEE d MMM HH:mm", Locale.FRANCE).format(Date(ms))

@Composable
private fun HomeScreen(goSettings: () -> Unit) {
    val ctx = LocalContext.current
    val runs by Repository.runs.collectAsState()
    val settings = remember { Settings(ctx) }
    val wm = remember { WorkManager.getInstance(ctx) }
    val manual by wm.getWorkInfosForUniqueWorkFlow(Scheduler.MANUAL).collectAsState(initial = emptyList())
    val auto by wm.getWorkInfosForUniqueWorkFlow(Scheduler.AUTO_NAME).collectAsState(initial = emptyList())
    val running = (manual + auto).any { it.state == WorkInfo.State.RUNNING } ||
        manual.any { it.state == WorkInfo.State.ENQUEUED }
    val next = auto.firstOrNull { it.state == WorkInfo.State.ENQUEUED }?.nextScheduleTimeMillis
    val last = runs.firstOrNull()

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
    ) {
        item {
            Text("Prono IA", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Foot & basket • cotes réelles + recherche IA • catégories strictes",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "v${com.perso.pronoia.BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            )
        }
        if (settings.anthropicKey.isBlank()) item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3B2F0B))) {
                Column(Modifier.padding(16.dp)) {
                    Text("Configuration requise", fontWeight = FontWeight.Bold)
                    Text("Ajoute ta clé API Anthropic (et idéalement une clé The Odds API gratuite) dans Réglages.")
                    TextButton(onClick = goSettings) { Text("Ouvrir les réglages") }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Dernière analyse : " + (last?.let { fmtDate(it.timestamp) } ?: "jamais"))
                    Text(
                        if (!settings.autoEnabled) "Analyse automatique : désactivée"
                        else "Prochaine analyse auto : " + (next?.takeIf { it > 0 && it < Long.MAX_VALUE }?.let { fmtDate(it) }
                            ?: "toutes les ${settings.intervalHours} h"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = { Scheduler.runNow(ctx) },
                        enabled = !running && settings.anthropicKey.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (running) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Analyse en cours (1 à 4 min)…")
                        } else {
                            Icon(Icons.Filled.Search, null); Spacer(Modifier.width(8.dp)); Text("Lancer une analyse maintenant")
                        }
                    }
                }
            }
        }
        if (last != null) {
            item { RunHeader(last) }
            runContent(last)
        }
        item { Disclaimer() }
    }
}

@Composable
fun RunHeader(run: AnalysisRun) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        run.error?.let {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF450A0A))) {
                Text("⚠️ $it", Modifier.padding(12.dp))
            }
        }
        if (run.summary.isNotBlank()) Text(run.summary, style = MaterialTheme.typography.bodyMedium)
        Text(
            "${run.candidatesCount} paris étudiés • ${run.searches} recherches web • coût ${"%.3f".format(run.costUsd)} $" +
                (run.oddsRemaining?.let { " • crédits cotes restants : $it" } ?: ""),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

fun androidx.compose.foundation.lazy.LazyListScope.runContent(run: AnalysisRun) {
    if (run.error == null) {
        val byCat = run.picks.groupBy { it.category }
        if (byCat[Category.SUPREME] == null) item {
            Text(
                "👑 Pas de Confiance suprême cette fois — c'est normal, elle n'apparaît que quand tout est aligné.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (run.picks.isEmpty()) item {
            Text("Aucun pari ne passe les filtres de sécurité. Mieux vaut ne rien jouer que jouer n'importe quoi.")
        }
        Category.entries.forEach { cat ->
            val list = byCat[cat] ?: return@forEach
            item {
                Column {
                    Text("${cat.emoji} ${cat.label}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(cat.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(list, key = { it.id }) { PickCard(run.id, it) }
        }
    }
}

@Composable
fun Disclaimer() {
    Text(
        "Aucun pari n'est garanti, même en Confiance suprême : les probabilités sont des estimations. " +
            "Ne mise que ce que tu peux perdre. Aide : Joueurs Info Service 09 74 75 13 13.",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun HistoryScreen() {
    val runs by Repository.runs.collectAsState()
    var open by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
    ) {
        item { Text("Historique", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        if (runs.isEmpty()) item { Text("Aucune analyse pour l'instant.") }
        runs.forEach { run ->
            item(key = "h" + run.id) {
                Card(onClick = { open = if (open == run.id) null else run.id }) {
                    Row(Modifier.padding(14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(fmtDate(run.timestamp) + " • " + run.trigger, fontWeight = FontWeight.SemiBold)
                            Text(
                                run.error ?: run.picks.groupingBy { it.category }.eachCount().entries
                                    .joinToString("  ") { "${it.key.emoji} ${it.value}" }.ifBlank { "Aucun pari retenu" },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Icon(if (open == run.id) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null)
                    }
                }
            }
            if (open == run.id) {
                item(key = "hh" + run.id) { RunHeader(run) }
                runContent(run)
            }
        }
    }
}

@Composable
private fun StatsScreen() {
    val ctx = LocalContext.current
    val runs by Repository.runs.collectAsState()
    val settings = remember { Settings(ctx) }
    val picks = runs.flatMap { it.picks }
    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 16.dp),
    ) {
        item {
            Text("Bilan", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Marque tes paris ✅/❌ pour mesurer la fiabilité réelle de chaque catégorie (mise fixe d'1 unité).",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items(Category.entries.toList()) { cat ->
            val settled = picks.filter { it.category == cat && (it.outcome == Outcome.WON || it.outcome == Outcome.LOST) }
            val won = settled.filter { it.outcome == Outcome.WON }
            val profit = won.sumOf { it.odds - 1 } - (settled.size - won.size)
            val expected = settled.map { it.safeProb }.average().takeIf { settled.isNotEmpty() }
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.padding(14.dp).fillMaxWidth()) {
                    Text("${cat.emoji} ${cat.label}", fontWeight = FontWeight.Bold)
                    if (settled.isEmpty()) Text("Pas encore de résultat saisi.", style = MaterialTheme.typography.bodySmall)
                    else {
                        Text("${won.size}/${settled.size} gagnés (${"%.0f".format(100.0 * won.size / settled.size)} %)" +
                            (expected?.let { " • attendu ≈ ${"%.0f".format(it * 100)} %" } ?: ""))
                        Text(
                            "Bénéfice : ${"%+.2f".format(profit)} u • ROI ${"%+.0f".format(100 * profit / settled.size)} %",
                            color = if (profit >= 0) Green else Color(0xFFF87171),
                        )
                    }
                }
            }
        }
        item {
            Text(
                "Dépense IA : ${"%.2f".format(settings.totalSpentUsd)} $ au total • " +
                    "${"%.2f".format(settings.spentThisMonth(java.time.YearMonth.now().toString()))} $ ce mois-ci",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
