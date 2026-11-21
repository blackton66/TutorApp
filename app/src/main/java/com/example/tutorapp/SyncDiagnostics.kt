package com.example.tutorapp

import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Диагностика синхронизации + примирение облака с приложением.
 */
object SyncDiagnostics {

    fun show(context: Context, db: AppDatabase) {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        val card = UiKit.card(context)
        fun dp(v: Int) = UiKit.dp(context, v)

        val statusBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiKit.roundedInt(UiKit.fieldBg(context), 14, context)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val queueBox = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        val progress = TextView(context).apply {
            textSize = 13f
            setTextColor(UiKit.accent(context))
            setPadding(0, 0, 0, dp(10))
        }

        fun refresh() {
            CoroutineScope(Dispatchers.IO).launch {
                val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
                val s = SyncQueueManager.status(context, db)
                val queue = db.syncQueueDao().getAll()
                withContext(Dispatchers.Main) {
                    statusBox.removeAllViews()
                    statusBox.addView(UiKit.infoRow(context, "Supabase настроен",
                        if (SupabaseClient.isConfigured()) "да" else "НЕТ",
                        if (SupabaseClient.isConfigured()) UiKit.GREEN else UiKit.RED))
                    statusBox.addView(UiKit.infoRow(context, "Облако включено",
                        if (prefs.getBoolean("cloud_sync_enabled", false)) "да" else "нет"))
                    statusBox.addView(UiKit.infoRow(context, "Realtime",
                        if (RealtimeManager.isRunning()) "подключен" else "не активен",
                        if (RealtimeManager.isRunning()) UiKit.GREEN else UiKit.GRAY))
                    statusBox.addView(UiKit.infoRow(context, "В очереди", "${s.pending}"))
                    statusBox.addView(UiKit.infoRow(context, "Ошибок", "${s.failed}",
                        if (s.failed > 0) UiKit.RED else UiKit.GREEN))
                    statusBox.addView(UiKit.infoRow(context, "Конфликтов", "${s.conflicts}",
                        if (s.conflicts > 0) UiKit.ORANGE else UiKit.GREEN))
                    statusBox.addView(UiKit.infoRow(context, "Отправлено",
                        if (s.lastSync.isBlank()) "—" else DateFmt.dateTime(s.lastSync)))
                    statusBox.addView(UiKit.infoRow(context, "Принято",
                        DateFmt.dateTime(prefs.getString("last_pull_at", "") ?: "")))
                    statusBox.addView(UiKit.infoRow(context, "Бэкап",
                        DateFmt.dateTime(AppSettings.lastBackupAt(context))))

                    queueBox.removeAllViews()
                    queueBox.addView(UiKit.sectionTitle(context, "Журнал очереди (последние ${queue.size})"))
                    if (queue.isEmpty()) {
                        queueBox.addView(TextView(context).apply {
                            text = "Очередь пуста"
                            textSize = 13f
                            setTextColor(UiKit.textHint(context))
                        })
                    } else {
                        queue.take(30).forEach { q ->
                            val color = when (q.status) {
                                "failed" -> UiKit.RED
                                "pending" -> UiKit.ORANGE
                                "sending" -> UiKit.ACCENT
                                else -> UiKit.GRAY
                            }
                            val row = LinearLayout(context).apply {
                                orientation = LinearLayout.VERTICAL
                                background = UiKit.roundedInt(UiKit.fieldBg(context), 10, context)
                                setPadding(dp(10), dp(8), dp(10), dp(8))
                                layoutParams = LinearLayout.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                                ).apply { bottomMargin = dp(5) }
                            }
                            row.addView(UiKit.infoRow(context,
                                "${q.tableName}#${q.entityId} · ${q.operation}",
                                "${q.status} · поп. ${q.attempts}", color))
                            if (q.lastError.isNotBlank()) {
                                row.addView(TextView(context).apply {
                                    text = q.lastError.take(120)
                                    textSize = 11f
                                    setTextColor(Color.parseColor(UiKit.RED))
                                })
                            }
                            queueBox.addView(row)
                        }
                    }
                }
            }
        }

        card.addView(UiKit.screenTitle(context, "Диагностика синхронизации"))
        card.addView(statusBox)
        card.addView(progress)
        card.addView(queueBox)

        card.addView(UiKit.primaryButton(context, "🔄 Примирить облако с приложением") {
            AlertDialog.Builder(context)
                .setTitle("Примирить облако?")
                .setMessage(
                    "1. Бэкап локальной базы\n" +
                            "2. Переотправка ВСЕХ записей в облако\n" +
                            "3. Все конфликты закрываются в пользу приложения\n" +
                            "4. Физическая чистка помеченных удалёнными в облаке\n\n" +
                            "Облако станет точной копией телефона."
                )
                .setPositiveButton("Примирить") { _, _ ->
                    CoroutineScope(Dispatchers.IO).launch {
                        val log = StringBuilder()
                        withContext(Dispatchers.Main) { progress.text = "Бэкап..." }
                        val b = AutoBackupManager.run(context, db, force = true)
                        log.appendLine("Бэкап: ${if (b.success) "ок" else b.error}")

                        withContext(Dispatchers.Main) { progress.text = "Переотправка всех записей..." }
                        val n = SyncQueueManager.enqueueAll(db)
                        var sentTotal = 0
                        var guard = 0
                        while (guard < 20) {
                            val sent = SyncQueueManager.processQueue(context, db)
                            sentTotal += sent
                            if (sent == 0) break
                            guard++
                        }
                        log.appendLine("Отправлено: $sentTotal из $n")

                        withContext(Dispatchers.Main) { progress.text = "Закрытие конфликтов..." }
                        val conflicts = db.syncConflictDao().getUnresolved()
                        conflicts.forEach { db.syncConflictDao().resolve(it.id, "local") }
                        log.appendLine("Конфликтов закрыто: ${conflicts.size}")

                        withContext(Dispatchers.Main) { progress.text = "Чистка облака..." }
                        val oldDays = AppSettings.cloudPurgeDays(context)
                        AppSettings.setCloudPurgeDays(context, 0)
                        val purged = SupabaseClient.purgeOldDeleted(context)
                        AppSettings.setCloudPurgeDays(context, oldDays)
                        log.appendLine("Удалено из облака: $purged")

                        withContext(Dispatchers.Main) {
                            progress.text = ""
                            refresh()
                            AlertDialog.Builder(context)
                                .setTitle("Примирение завершено")
                                .setMessage(log.toString())
                                .setPositiveButton("OK", null).show()
                        }
                    }
                }
                .setNegativeButton("Отмена", null).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        card.addView(UiKit.secondaryButton(context, "📤 Полная переотправка") {
            CoroutineScope(Dispatchers.IO).launch {
                val n = SyncQueueManager.enqueueAll(db)
                withContext(Dispatchers.Main) {
                    progress.text = "В очередь добавлено: $n"
                    refresh()
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        card.addView(UiKit.secondaryButton(context, "♻️ Повторить неудачные") {
            CoroutineScope(Dispatchers.IO).launch {
                val n = SyncQueueManager.retryFailed(db)
                withContext(Dispatchers.Main) {
                    progress.text = "Повторов: $n"
                    refresh()
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        card.addView(UiKit.secondaryButton(context, "🗑 Почистить облако сейчас") {
            AlertDialog.Builder(context)
                .setTitle("Физически удалить помеченные?")
                .setMessage("Все строки с is_deleted=true в облаке будут удалены безвозвратно. Сначала делается бэкап.")
                .setPositiveButton("Удалить") { _, _ ->
                    CoroutineScope(Dispatchers.IO).launch {
                        AutoBackupManager.run(context, db, force = true)
                        val oldDays = AppSettings.cloudPurgeDays(context)
                        AppSettings.setCloudPurgeDays(context, 0)
                        val purged = SupabaseClient.purgeOldDeleted(context)
                        AppSettings.setCloudPurgeDays(context, oldDays)
                        withContext(Dispatchers.Main) {
                            progress.text = "Удалено: $purged"
                            refresh()
                        }
                    }
                }
                .setNegativeButton("Отмена", null).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })

        card.addView(UiKit.secondaryButton(context, "Закрыть") { dialog.dismiss() })

        refresh()
        dialog.setContentView(ScrollView(context).apply { addView(card) })
        dialog.show()
        dialog.window?.setLayout(
            (context.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
}