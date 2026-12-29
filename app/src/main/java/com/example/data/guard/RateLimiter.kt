package com.example.data.guard

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.ceil

class RateLimiter(
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val mutex = Mutex()
    private var nextAllowedAtMs: Long = 0L
    private var tickerJob: Job? = null

    private val _remainingSeconds = MutableStateFlow(0)
    val remainingSeconds: StateFlow<Int> = _remainingSeconds.asStateFlow()

    suspend fun remainingCooldownSeconds(): Int = mutex.withLock {
        computeRemainingSeconds(clockMs())
    }

    suspend fun tryAcquireOrRemaining(minGapSeconds: Int): Int = mutex.withLock {
        val now = clockMs()
        val remaining = computeRemainingSeconds(now)
        if (remaining > 0) {
            startTicker()
            return@withLock remaining
        }
        val gapMs = minGapSeconds.coerceAtLeast(1) * 1000L
        nextAllowedAtMs = now + gapMs
        startTicker()
        0
    }

    suspend fun applyPenaltyCooldown(seconds: Int) = mutex.withLock {
        val target = clockMs() + seconds.coerceAtLeast(1) * 1000L
        if (target > nextAllowedAtMs) {
            nextAllowedAtMs = target
        }
        startTicker()
    }

    suspend fun reset() = mutex.withLock {
        nextAllowedAtMs = 0L
        _remainingSeconds.value = 0
        tickerJob?.cancel()
        tickerJob = null
    }

    private fun computeRemainingSeconds(nowMs: Long): Int {
        val diff = nextAllowedAtMs - nowMs
        return if (diff <= 0L) 0 else ceil(diff / 1000.0).toInt()
    }

    private fun startTicker() {
        tickerJob?.cancel()
        val initial = computeRemainingSeconds(clockMs())
        _remainingSeconds.value = initial
        if (initial <= 0) return

        tickerJob = scope.launch {
            while (true) {
                val left = computeRemainingSeconds(clockMs())
                _remainingSeconds.value = left
                if (left <= 0) break
                delay(250L)
            }
        }
    }
}
