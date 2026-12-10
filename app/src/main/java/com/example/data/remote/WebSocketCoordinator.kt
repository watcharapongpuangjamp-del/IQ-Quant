package com.example.data.remote

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.WebSocket

enum class WsChannel {
    MARKET,
    SIGNALS,
    TRADING,
    SYSTEM,
}

/**
 * Coordinates WebSocket connections for all 4 real-time IQ Quant channels
 * (/ws/market, /ws/signals, /ws/trading, /ws/system) with exponential backoff
 * auto-reconnect (2s -> 4s -> 8s -> 16s -> 30s).
 */
class WebSocketCoordinator(
    private val scope: CoroutineScope,
    private val openChannel: suspend (
        channel: WsChannel,
        onMessage: (String) -> Unit,
        onStatusChanged: (Boolean, String?) -> Unit,
    ) -> WebSocket?,
) {
    private val channelJobs = mutableMapOf<WsChannel, Job>()
    private val activeSockets = mutableMapOf<WsChannel, WebSocket>()

    fun startChannel(
        channel: WsChannel,
        onMessage: (String) -> Unit,
        onStatusChanged: (Boolean, String?) -> Unit,
    ) {
        stopChannel(channel, resetStatus = false)
        channelJobs[channel] = scope.launch {
            var backoffMs = INITIAL_BACKOFF_MS
            while (isActive) {
                val closedSignal = CompletableDeferred<Unit>()
                var connected = false
                val ws = runCatching {
                    openChannel(
                        channel,
                        onMessage,
                    ) { isConnected, _ ->
                        onStatusChanged(isConnected, null)
                        if (isConnected) {
                            connected = true
                            backoffMs = INITIAL_BACKOFF_MS
                        } else if (!closedSignal.isCompleted) {
                            closedSignal.complete(Unit)
                        }
                    }
                }.getOrNull()

                if (ws == null) {
                    onStatusChanged(false, null)
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
                    continue
                }

                activeSockets[channel] = ws
                try {
                    closedSignal.await()
                } finally {
                    activeSockets.remove(channel)
                    runCatching { ws.close(1000, "Reconnecting") }
                }

                if (!isActive) break
                if (!connected) {
                    onStatusChanged(false, null)
                }
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
            }
        }
    }

    fun stopChannel(channel: WsChannel, resetStatus: Boolean = true) {
        channelJobs.remove(channel)?.cancel()
        activeSockets.remove(channel)?.close(1000, "Channel stopped")
        if (resetStatus) {
            // callers manage UI state reset cleanly
        }
    }

    fun stopAll() {
        WsChannel.entries.forEach { stopChannel(it, resetStatus = false) }
    }

    companion object {
        private const val INITIAL_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 30_000L
    }
}
