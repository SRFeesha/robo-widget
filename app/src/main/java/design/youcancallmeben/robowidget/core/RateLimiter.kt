package design.youcancallmeben.robowidget.core

/**
 * Rate limits from docs/roborock-api.md (the python library's own limits), enforced
 * against timestamps persisted on disk: login 1/s 3/m 10/h 20/d, device list
 * 1/s 3/m 5/h 40/d.
 */
class RateLimiter(private val store: SettingsStore) {
    data class Bucket(val name: String, val limits: List<Pair<Int, Long>>) {
        companion object {
            val LOGIN = Bucket("login", listOf(1 to 1_000L, 3 to 60_000L, 10 to 3_600_000L, 20 to 86_400_000L))
            val DEVICES = Bucket("devices", listOf(1 to 1_000L, 3 to 60_000L, 5 to 3_600_000L, 40 to 86_400_000L))
        }
    }

    /** True when the bucket has capacity at [now]; records the event when it does. */
    suspend fun tryAcquire(bucket: Bucket, now: Long = System.currentTimeMillis()): Boolean {
        val events = store.rateEventsNow()[bucket.name].orEmpty()
        val cutoff = now - bucket.limits.maxOf { it.second }
        val recent = events.filter { it >= cutoff }
        val allowed = bucket.limits.all { (maxCount, windowMs) ->
            recent.count { it >= now - windowMs } < maxCount
        }
        store.replaceRateEvents(bucket.name, if (allowed) recent + now else recent)
        return allowed
    }
}
