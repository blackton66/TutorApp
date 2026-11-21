package com.example.tutorapp

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Realtime-синхронизация через Supabase Realtime (websocket).
 * Любое изменение на сервере (телефон, ПК, веб) мгновенно
 * подтягивается сюда и обновляет интерфейс.
 */
object RealtimeManager {

    private const val TAG = "Realtime"
    private const val TOPIC = "realtime:itutor"

    private val TABLES = listOf(
        "students", "lessons", "payments", "booking_requests", "price_history"
    )

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var client: OkHttpClient? = null
    private var ws: WebSocket? = null
    private var started = false
    private var reconnectDelay = 5_000L
    private var refCounter = 0
    private var heartbeatJob: Job? = null
    private var pullJob: Job? = null

    /** Вызывается в главном потоке после применения удалённых изменений. */
    var onRemoteChanged: (() -> Unit)? = null

    fun start(context: Context) {
        val ctx = context.applicationContext
        if (started || !SupabaseClient.isConfigured()) return
        val prefs = ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("cloud_sync_enabled", false)) return
        started = true
        reconnectDelay = 5_000L
        connect(ctx)
    }

    fun stop() {
        started = false
        heartbeatJob?.cancel()
        pullJob?.cancel()
        ws?.close(1000, "stop")
        ws = null
    }

    fun isRunning() = started

    private fun nextRef(): String {
        refCounter++
        return refCounter.toString()
    }

    private fun connect(ctx: Context) {
        if (!started) return

        val c = client ?: OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build().also { client = it }

        val host = SupabaseClient.SUPABASE_URL.substringAfter("https://")
        val url = "wss://$host/realtime/v1/websocket" +
                "?apikey=${SupabaseClient.SUPABASE_KEY}&vsn=1.0.0"

        val request = Request.Builder().url(url).build()
        Log.d(TAG, "подключение к $host")

        ws = c.newWebSocket(request, object : WebSocketListener() {

            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d(TAG, "соединение открыто")
                reconnectDelay = 5_000L

                val changes = JSONArray()
                TABLES.forEach { t ->
                    changes.put(JSONObject().apply {
                        put("schema", "public")
                        put("table", t)
                    })
                }
                val ref = nextRef()
                val join = JSONObject().apply {
                    put("topic", TOPIC)
                    put("event", "phx_join")
                    put("ref", ref)
                    put("join_ref", ref)
                    put("payload", JSONObject().apply {
                        put("config", JSONObject().apply {
                            put("broadcast", JSONObject().put("self", false))
                            put("presence", JSONObject().put("key", ""))
                            put("postgres_changes", changes)
                            put("private", false)
                        })
                        put("access_token", SupabaseClient.SUPABASE_KEY)
                    })
                }
                webSocket.send(join.toString())

                heartbeatJob?.cancel()
                heartbeatJob = scope.launch {
                    while (isActive) {
                        delay(25_000)
                        val hb = JSONObject().apply {
                            put("topic", "phoenix")
                            put("event", "heartbeat")
                            put("payload", JSONObject())
                            put("ref", nextRef())
                        }
                        runCatching { webSocket.send(hb.toString()) }
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val msg = JSONObject(text)
                    if (msg.optString("topic") != TOPIC) return
                    if (msg.optString("event") != "postgres_changes") return
                    val data = msg.optJSONObject("payload")?.optJSONObject("data") ?: return
                    val table = data.optString("table")
                    val type = data.optString("type")
                    Log.d(TAG, "⇄ сервер: $type $table")
                    schedulePull(ctx)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "соединение закрыто: $code")
                scheduleReconnect(ctx)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "обрыв: ${t.message}")
                scheduleReconnect(ctx)
            }
        })
    }

    private fun scheduleReconnect(ctx: Context) {
        heartbeatJob?.cancel()
        if (!started) return
        scope.launch {
            delay(reconnectDelay)
            reconnectDelay = (reconnectDelay * 2).coerceAtMost(60_000)
            connect(ctx)
        }
    }

    /**
     * Дебаунс 1.2 с: пакет изменений тянем одним запросом.
     * Сначала пушим свою очередь, потом принимаем чужое.
     */
    private fun schedulePull(ctx: Context) {
        pullJob?.cancel()
        pullJob = scope.launch {
            delay(1200)
            val db = AppDatabase.getDatabase(ctx)
            val prefs = ctx.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            val since = prefs.getString("last_sync_at", "") ?: ""

            runCatching { SyncQueueManager.processQueue(ctx, db) }
            SupabaseClient.pullChanges(db, since)
            prefs.edit().putString("last_sync_at", SyncQueueManager.nowIso()).apply()
            BookingSync.pullRequests(ctx, db)

            withContext(Dispatchers.Main) {
                TodayWidgetProvider.refreshAll(ctx)
                onRemoteChanged?.invoke()
            }
        }
    }
}