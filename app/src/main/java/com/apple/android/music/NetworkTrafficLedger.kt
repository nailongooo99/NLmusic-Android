package com.apple.android.music

import android.content.Context
import android.net.TrafficStats
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import java.time.LocalDate

/** Persist positive UID counter deltas, not absolute since-boot counters.
 * No packet interception, location, or elevated permission. Dates denote sampling
 * days; intervals crossing midnight are attributed to the later sample. */
internal object NetworkTrafficLedger {
    data class Total(val rx: Long, val tx: Long, val observed: Boolean)
    private fun prefs(context: Context) =
        context.getSharedPreferences("network_traffic_ledger_v1", Context.MODE_PRIVATE)

    @Synchronized fun sample(context: Context) {
        val rx = TrafficStats.getUidRxBytes(Process.myUid())
        val tx = TrafficStats.getUidTxBytes(Process.myUid())
        if (rx < 0 || tx < 0) return
        val now = SystemClock.elapsedRealtime()
        val boot = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1) }
            .getOrDefault(-1)
        val p = prefs(context)
        val oldRx = p.getLong("lastRx", -1)
        val oldTx = p.getLong("lastTx", -1)
        val oldTime = p.getLong("elapsed", Long.MAX_VALUE)
        val oldBoot = p.getInt("boot", -1)
        val valid = oldRx >= 0 && oldTx >= 0 && rx >= oldRx && tx >= oldTx &&
            now >= oldTime && (boot < 0 || oldBoot < 0 || boot == oldBoot)
        val day = LocalDate.now().toString()
        val editor = p.edit().putLong("lastRx", rx).putLong("lastTx", tx)
            .putLong("elapsed", now).putInt("boot", boot)
        if (valid) {
            editor.putLong("rx:$day", p.getLong("rx:$day", 0) + rx - oldRx)
                .putLong("tx:$day", p.getLong("tx:$day", 0) + tx - oldTx)
        }
        editor.apply()
    }

    @Synchronized fun daily(context: Context, start: LocalDate, end: LocalDate): Map<LocalDate, Total> {
        val result = mutableMapOf<LocalDate, Total>()
        for ((key, value) in prefs(context).all) {
            if (value !is Long || (!key.startsWith("rx:") && !key.startsWith("tx:"))) continue
            val day = runCatching { LocalDate.parse(key.substring(3)) }.getOrNull() ?: continue
            if (day.isBefore(start) || day.isAfter(end)) continue
            val old = result[day] ?: Total(0, 0, true)
            result[day] = if (key.startsWith("rx:")) old.copy(rx = value.coerceAtLeast(0))
                else old.copy(tx = value.coerceAtLeast(0))
        }
        return result
    }

    @Synchronized fun total(context: Context, start: LocalDate, end: LocalDate): Total {
        val values = prefs(context).all
        var rx = 0L
        var tx = 0L
        var observed = false
        for ((key, value) in values) {
            if (value !is Long || !key.startsWith("rx:") && !key.startsWith("tx:")) continue
            val day = runCatching { LocalDate.parse(key.substring(3)) }.getOrNull() ?: continue
            if (day.isBefore(start) || day.isAfter(end)) continue
            observed = true
            if (key.startsWith("rx:")) rx += value else tx += value
        }
        return Total(rx, tx, observed)
    }
}
