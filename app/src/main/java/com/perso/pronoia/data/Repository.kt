package com.perso.pronoia.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import java.io.File

/** Stockage local de l'historique des analyses (fichier JSON, 40 dernières). */
object Repository {
    private const val MAX_RUNS = 40
    private val lock = Any()
    private val _runs = MutableStateFlow<List<AnalysisRun>>(emptyList())
    val runs: StateFlow<List<AnalysisRun>> = _runs
    private var loaded = false

    private fun file(ctx: Context) = File(ctx.filesDir, "runs.json")

    fun load(ctx: Context) = synchronized(lock) {
        if (loaded) return@synchronized
        val f = file(ctx)
        _runs.value = if (f.exists()) runCatching {
            val a = JSONArray(f.readText())
            (0 until a.length()).map { AnalysisRun.fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList()) else emptyList()
        loaded = true
    }

    private fun persist(ctx: Context, list: List<AnalysisRun>) {
        val a = JSONArray().apply { list.forEach { put(it.toJson()) } }
        val tmp = File(ctx.filesDir, "runs.json.tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(file(ctx))
        _runs.value = list
    }

    fun add(ctx: Context, run: AnalysisRun) = synchronized(lock) {
        load(ctx)
        persist(ctx, (listOf(run) + _runs.value).take(MAX_RUNS))
    }

    fun setOutcome(ctx: Context, runId: String, pickId: String, outcome: Outcome) = synchronized(lock) {
        load(ctx)
        persist(ctx, _runs.value.map { r ->
            if (r.id != runId) r else r.copy(picks = r.picks.map { if (it.id == pickId) it.copy(outcome = outcome) else it })
        })
    }

    fun clear(ctx: Context) = synchronized(lock) { persist(ctx, emptyList()) }
}
