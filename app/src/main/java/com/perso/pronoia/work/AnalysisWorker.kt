package com.perso.pronoia.work

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.perso.pronoia.PronoApp
import com.perso.pronoia.data.Category
import com.perso.pronoia.data.Repository
import com.perso.pronoia.data.Settings
import com.perso.pronoia.engine.AnalysisEngine
import com.perso.pronoia.ui.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class AnalysisWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun getForegroundInfo(): ForegroundInfo = progressInfo()

    override suspend fun doWork(): Result {
        // Service de premier plan pour ne pas être coupé pendant la recherche (peut être refusé en arrière-plan : pas grave).
        runCatching { setForeground(progressInfo()) }

        val trigger = inputData.getString("trigger") ?: "auto"
        val run = withContext(Dispatchers.IO) { AnalysisEngine(applicationContext).run(trigger) }
        Repository.add(applicationContext, run)
        notifyResult(run.error, run.picks.groupingBy { it.category }.eachCount())
        return Result.success()
    }

    private fun progressInfo(): ForegroundInfo {
        val n = NotificationCompat.Builder(applicationContext, PronoApp.CHANNEL_PROGRESS)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Analyse des matchs en cours…")
            .setContentText("Cotes, blessures, forme, avis des pros")
            .setOngoing(true)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(1001, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else ForegroundInfo(1001, n)
    }

    private fun notifyResult(error: String?, counts: Map<Category, Int>) {
        val ctx = applicationContext
        if (!Settings(ctx).notifications) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        val text = when {
            error != null -> "⚠️ $error"
            counts.isEmpty() -> "Aucun pari assez sûr cette fois. Mieux vaut s'abstenir."
            else -> Category.entries.filter { counts.containsKey(it) }.joinToString("  ") { "${it.emoji} ${counts[it]}" }
        }
        val pi = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, PronoApp.CHANNEL_RESULTS)
            .setSmallIcon(android.R.drawable.star_on)
            .setContentTitle(if (counts[Category.SUPREME] != null) "👑 Confiance suprême disponible !" else "Nouveaux pronos")
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(2002, n) }
    }
}

object Scheduler {
    private const val AUTO = "auto-analysis"
    const val MANUAL = "manual-analysis"

    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** (Re)programme ou annule l'analyse automatique selon les paramètres. */
    fun apply(context: Context, resetTimer: Boolean = false) {
        val s = Settings(context)
        val wm = WorkManager.getInstance(context)
        if (!s.autoEnabled) {
            wm.cancelUniqueWork(AUTO)
            return
        }
        val hours = s.intervalHours.toLong()
        val req = PeriodicWorkRequestBuilder<AnalysisWorker>(hours, TimeUnit.HOURS)
            .setConstraints(network)
            .setInitialDelay(hours, TimeUnit.HOURS)
            .setInputData(workDataOf("trigger" to "auto"))
            .addTag("interval-$hours")
            .build()
        wm.enqueueUniquePeriodicWork(
            AUTO,
            if (resetTimer) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE else ExistingPeriodicWorkPolicy.UPDATE,
            req,
        )
    }

    fun runNow(context: Context) {
        val req = OneTimeWorkRequestBuilder<AnalysisWorker>()
            .setConstraints(network)
            .setInputData(workDataOf("trigger" to "manuel"))
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(MANUAL, ExistingWorkPolicy.KEEP, req)
    }

    const val AUTO_NAME = AUTO
}
