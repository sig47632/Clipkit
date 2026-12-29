package com.example.data.guard

import com.example.data.model.AiProvider
import com.example.data.model.QuotaStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

interface DailyCounterStore {
    fun observeCount(provider: AiProvider, dateKey: String): Flow<Int>
    suspend fun getCount(provider: AiProvider, dateKey: String): Int
    suspend fun setCount(provider: AiProvider, dateKey: String, count: Int)
}

class QuotaGuard(
    private val store: DailyCounterStore,
    private val todayProvider: () -> String = { currentDateKey() },
) {
    fun observeStatus(provider: AiProvider, dailyLimit: Int): Flow<QuotaStatus> {
        val dateKey = todayProvider()
        return store.observeCount(provider, dateKey).map { used ->
            QuotaStatus(
                dateKey = dateKey,
                usedToday = used.coerceAtLeast(0),
                dailyLimit = dailyLimit.coerceAtLeast(1),
            )
        }
    }

    suspend fun getStatus(provider: AiProvider, dailyLimit: Int): QuotaStatus {
        val dateKey = todayProvider()
        val used = store.getCount(provider, dateKey).coerceAtLeast(0)
        return QuotaStatus(
            dateKey = dateKey,
            usedToday = used,
            dailyLimit = dailyLimit.coerceAtLeast(1),
        )
    }

    suspend fun recordUsage(provider: AiProvider, dailyLimit: Int): QuotaStatus {
        val dateKey = todayProvider()
        val next = store.getCount(provider, dateKey).coerceAtLeast(0) + 1
        store.setCount(provider, dateKey, next)
        return QuotaStatus(
            dateKey = dateKey,
            usedToday = next,
            dailyLimit = dailyLimit.coerceAtLeast(1),
        )
    }

    suspend fun resetToday(provider: AiProvider, dailyLimit: Int): QuotaStatus {
        val dateKey = todayProvider()
        store.setCount(provider, dateKey, 0)
        return QuotaStatus(
            dateKey = dateKey,
            usedToday = 0,
            dailyLimit = dailyLimit.coerceAtLeast(1),
        )
    }

    companion object {
        fun currentDateKey(nowMillis: Long = System.currentTimeMillis()): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
        }
    }
}
