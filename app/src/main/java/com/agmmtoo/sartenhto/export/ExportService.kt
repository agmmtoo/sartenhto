package com.agmmtoo.sartenhto.export

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.util.Log
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.agmmtoo.sartenhto.MainActivity
import com.agmmtoo.sartenhto.R
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Keeps an export running, with a progress notification, when the user leaves the app. */
class ExportService : Service() {
    private val scope = MainScope()
    private var job: Job? = null
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        NotificationManagerCompat.from(this).createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(getString(R.string.export_channel))
                .build(),
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            job?.cancel()
            if (job == null) stopSelf()
            return START_NOT_STICKY
        }
        startForeground(PROGRESS_ID, progressNotification(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        val request = Exports.takeRequest()
        if (request != null) {
            notifications.cancel(RESULT_ID)
            job = scope.launch { run(request) }
        } else if (job == null) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private suspend fun run(request: ExportRequest) {
        // Files here can only be left over from an export that was killed.
        val folder = File(cacheDir, "export").apply { deleteRecursively(); mkdirs() }
        var result: ExportStatus = ExportStatus.Idle
        try {
            val output = File(folder, "video.mp4")
            var shownPercent = 0
            val onProgress: (Float) -> Unit = {
                Exports.update(ExportStatus.Running(it))
                val percent = (it * 100).roundToInt()
                if (percent != shownPercent) {
                    shownPercent = percent
                    notifications.notify(PROGRESS_ID, progressNotification(percent))
                }
            }
            val video = if (request.quality == ExportQuality.Quick) {
                quickExport(this, request.video, request.cues, request.name, output, onProgress)
            } else {
                VideoExporter(this).export(request.video, request.cues, request.look, output, request.quality, onProgress)
                saveToGallery(this, output, request.name)
            }
            result = ExportStatus.Done(video, request.quality)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Codec faults on some devices surface as arbitrary runtime exceptions.
            Log.e(TAG, "Export failed", e)
            val full = folder.usableSpace < LOW_SPACE_BYTES
            result = ExportStatus.Failed(
                when {
                    full -> R.string.export_no_space
                    request.quality == ExportQuality.Quick -> R.string.export_quick_failed
                    else -> R.string.export_failed
                },
            )
        } finally {
            folder.deleteRecursively()
            finish(result)
        }
    }

    private fun finish(result: ExportStatus) {
        job = null
        // A timeout has already reported its own result.
        if (Exports.status.value is ExportStatus.Running) Exports.update(result)
        stopForeground(STOP_FOREGROUND_REMOVE)
        when (result) {
            is ExportStatus.Done -> notifications.notify(RESULT_ID, resultNotification(R.string.export_done, viewIntent(result.video)))
            is ExportStatus.Failed -> notifications.notify(RESULT_ID, resultNotification(result.message, appIntent()))
            else -> Unit
        }
        stopSelf()
    }

    /** Android allows media processing in the background for six hours a day. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        Exports.update(ExportStatus.Failed(R.string.export_timeout))
        notifications.notify(RESULT_ID, resultNotification(R.string.export_timeout, appIntent()))
        job?.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun progressNotification(percent: Int): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_export)
            .setContentTitle(getString(R.string.exporting))
            .setContentText("$percent%")
            .setShortCriticalText("$percent%")
            .setStyle(NotificationCompat.ProgressStyle().setProgress(percent))
            .setRequestPromotedOngoing(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, appIntent(), PendingIntent.FLAG_IMMUTABLE))
            .addAction(
                0,
                getString(R.string.cancel),
                PendingIntent.getService(this, 0, cancelIntent(this), PendingIntent.FLAG_IMMUTABLE),
            )
            .build()

    private fun resultNotification(title: Int, intent: Intent): Notification =
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_export)
            .setContentTitle(getString(title))
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
            .build()

    private fun appIntent() = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)

    companion object {
        private const val TAG = "Export"
        private const val CHANNEL = "export"
        private const val PROGRESS_ID = 1
        private const val RESULT_ID = 2
        private const val ACTION_CANCEL = "cancel"
        private const val LOW_SPACE_BYTES = 200_000_000L

        internal fun cancelIntent(context: Context) =
            Intent(context, ExportService::class.java).setAction(ACTION_CANCEL)
    }
}

fun viewIntent(video: Uri): Intent =
    Intent(Intent.ACTION_VIEW).setDataAndType(video, "video/mp4").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

fun shareIntent(video: Uri): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).setType("video/mp4")
        .putExtra(Intent.EXTRA_STREAM, video)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    null,
)
