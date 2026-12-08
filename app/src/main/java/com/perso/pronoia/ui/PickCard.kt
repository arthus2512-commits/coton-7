package com.perso.pronoia.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.perso.pronoia.data.Category
import com.perso.pronoia.data.Outcome
import com.perso.pronoia.data.Pick
import com.perso.pronoia.data.Repository
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun categoryColor(c: Category) = when (c) {
    Category.SUPREME -> Color(0xFFFACC15)
    Category.CONFIANCE -> Color(0xFF4ADE80)
    Category.SEMI -> Color(0xFFFDE047)
    Category.COMBINE -> Color(0xFF60A5FA)
    Category.VALUE -> Color(0xFFC084FC)
    Category.PORC -> Color(0xFFF472B6)
}

private fun fmtKickoff(iso: String): String = runCatching {
    DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.FRANCE)
        .format(Instant.parse(iso).atZone(ZoneId.systemDefault()))
}.getOrDefault(iso)

@Composable
fun PickCard(runId: String, pick: Pick) {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    var expanded by remember { mutableStateOf(false) }
    val color = categoryColor(pick.category)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${pick.category.emoji} ${pick.category.label}".uppercase(),
                    color = color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text("${pick.league} • ${fmtKickoff(pick.kickoff)}", style = MaterialTheme.typography.labelSmall)
            }
            Text(pick.match, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(pick.selection, fontWeight = FontWeight.Bold)
                    Text(pick.market, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("@ ${"%.2f".format(pick.odds)}", style = MaterialTheme.typography.titleLarge, color = color, fontWeight = FontWeight.Bold)
                    Text(pick.bookmaker, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(
                "Proba retenue ${"%.0f".format(pick.safeProb * 100)} %" +
                    " • IA ${"%.0f".format(pick.aiProb * 100)} %" +
                    (pick.marketProb?.let { " • marché ${"%.0f".format(it * 100)} %" } ?: "") +
                    " • espérance ${"%+.0f".format(pick.ev * 100)} %",
                style = MaterialTheme.typography.labelMedium,
            )

            if (expanded) {
                HorizontalDivider(Modifier.padding(vertical = 6.dp))
                if (pick.reasoning.isNotBlank()) Text(pick.reasoning, style = MaterialTheme.typography.bodyMedium)
                if (pick.keyFactors.isNotEmpty()) {
                    Text("Points clés", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    pick.keyFactors.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
                if (pick.proOpinion.isNotBlank()) {
                    Text("Avis des pronostiqueurs", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    Text(pick.proOpinion, style = MaterialTheme.typography.bodySmall)
                }
                if (pick.risks.isNotEmpty()) {
                    Text("Risques", fontWeight = FontWeight.Bold, color = Color(0xFFF87171), modifier = Modifier.padding(top = 6.dp))
                    pick.risks.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
                if (pick.sources.isNotEmpty()) {
                    Text("Sources", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    pick.sources.take(6).forEach { s ->
                        Text(
                            s, style = MaterialTheme.typography.bodySmall, color = Color(0xFF93C5FD),
                            textDecoration = TextDecoration.Underline, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { runCatching { uri.openUri(s) } },
                        )
                    }
                }
                Text("Qualité des données : ${pick.dataQuality}", style = MaterialTheme.typography.labelSmall)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (expanded) "Masquer" else "Détails ▾",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                listOf(Outcome.WON to "✅", Outcome.LOST to "❌", Outcome.VOID to "↩️").forEach { (o, e) ->
                    FilterChip(
                        selected = pick.outcome == o,
                        onClick = {
                            Repository.setOutcome(ctx, runId, pick.id, if (pick.outcome == o) Outcome.PENDING else o)
                        },
                        label = { Text(e) },
                    )
                }
            }
        }
    }
}
