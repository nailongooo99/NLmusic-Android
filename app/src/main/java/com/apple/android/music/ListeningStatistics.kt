package com.apple.android.music

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.SystemClock
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** One durable, device-local (day, hour, song) aggregate. No stream URL or user identifiers. */
data class ListeningRecord(
    val day: String, val hour: Int, val key: String, val title: String,
    val artist: String, val platform: String, val millis: Long, val plays: Int,
)
data class ListeningDay(val day: String, val millis: Long, val songs: Int)
data class ListeningRank(val label: String, val subtitle: String, val millis: Long, val plays: Int)
data class ListeningSnapshot(
    val today: Long = 0, val week: Long = 0, val month: Long = 0, val total: Long = 0,
    val uniqueSongs: Int = 0, val plays: Int = 0,
    val trend: List<ListeningDay> = emptyList(),
    val calendar: List<ListeningDay> = emptyList(),
    val songs: List<ListeningRank> = emptyList(),
    val artists: List<ListeningRank> = emptyList(),
    val dayparts: List<Pair<String, Long>> = emptyList(),
    val streak: Int = 0,
)

/**
 * Inspired by LX's history/backup data ownership: accumulate actual ExoPlayer listening time,
 * not jumps in seek position, buffering, or displayed song duration. A play counts only after
 * >=30s (or >=50% for tracks shorter than a minute, minimum 5s) of *heard* content.
 */
class ListeningStatistics(context: Context) : SQLiteOpenHelper(context.applicationContext, "nailong_listening.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE listening(
            day TEXT NOT NULL, hour INTEGER NOT NULL, track_key TEXT NOT NULL,
            title TEXT NOT NULL, artist TEXT NOT NULL, platform TEXT NOT NULL,
            millis INTEGER NOT NULL DEFAULT 0, plays INTEGER NOT NULL DEFAULT 0,
            PRIMARY KEY(day, hour, track_key))""")
        db.execSQL("CREATE INDEX idx_listening_song ON listening(track_key)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    private var sessionKey = ""
    private var sessionMillis = 0L
    private var counted = false
    private var lastClock = 0L
    private var lastWasPlaying = false
    private var pending = 0L
    private var pendingPlay = 0
    private var pendingSong: MusicTrack? = null
    private var pendingDay = ""
    private var pendingHour = -1
    private val format = DateTimeFormatter.ISO_LOCAL_DATE

    // All SQLite IO (including reads and backup restore) is serialized off the UI
    // thread. The pending queue remains in memory after a failed transaction so the
    // following flush can retry without dropping listened milliseconds or play counts.
    private val writer = Executors.newSingleThreadExecutor { task ->
        Thread(task, "NailongStatistics-IO").apply { isDaemon = true }
    }
    private val queuedRows = ArrayDeque<ListeningRecord>()
    private val queueLock = Any()
    private val backupChanges = java.util.concurrent.atomic.AtomicLong()
    internal fun backupRevision(): Long = backupChanges.get()
    private val countedPlays = androidx.compose.runtime.mutableLongStateOf(0L)
    internal val playCountRevision: Long get() = countedPlays.longValue


    /** Called on the player thread; never performs a database operation. */
    @Synchronized fun observe(song: MusicTrack?, playing: Boolean, actualDurationMs: Long = song?.duration ?: 0L) {
        val now = SystemClock.elapsedRealtime()
        val key = song?.let { "${it.platform.key}:${it.id}" }.orEmpty()
        if (key != sessionKey) {
            flushLocked()
            sessionKey = key
            sessionMillis = 0L
            counted = false
            lastWasPlaying = false
            lastClock = 0L
        }
        val clockDate = LocalDate.now().format(format)
        val hour = java.time.LocalTime.now().hour
        if ((pending > 0L || pendingPlay > 0) &&
            (pendingDay != clockDate || pendingHour != hour)) flushLocked()
        // Never count time spent paused, waiting for an audio focus change, or buffering.
        val delta = if (playing && lastWasPlaying) (now - lastClock).coerceIn(0L, 1_500L) else 0L
        lastClock = now
        lastWasPlaying = playing
        if (song != null && delta > 0) {
            pendingSong = song
            pendingDay = clockDate
            pendingHour = hour
            pending += delta
            backupChanges.incrementAndGet()
            sessionMillis += delta
            val threshold = if (actualDurationMs in 1..59_999)
                (actualDurationMs / 2).coerceAtLeast(5_000L) else 30_000L
            if (!counted && sessionMillis >= threshold) {
                counted = true
                pendingPlay++
            }
            if (pending >= 10_000L || pendingPlay > 0) flushLocked()
        }
        if (!playing) flushLocked()
    }

    @Synchronized fun finish() {
        flushLocked()
        lastWasPlaying = false
        lastClock = 0L
    }

    /** Replaying the same media item must count a new listen after its own threshold. */
    @Synchronized fun restartSession() {
        flushLocked()
        sessionMillis = 0L
        counted = false
        lastWasPlaying = false
        lastClock = 0L
    }

    private fun insert(db: SQLiteDatabase, row: ListeningRecord) {
        db.execSQL("""INSERT INTO listening(day,hour,track_key,title,artist,platform,millis,plays)
            VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(day,hour,track_key) DO UPDATE SET
            millis=millis+excluded.millis, plays=plays+excluded.plays,
            title=excluded.title, artist=excluded.artist, platform=excluded.platform""",
            arrayOf<Any>(row.day, row.hour, row.key, row.title.take(200), row.artist.take(200),
                row.platform, row.millis, row.plays))
    }

    /** Transfers counters to a durable write queue; no disk IO on the player's thread. */
    private fun flushLocked() {
        val song = pendingSong ?: return
        if (pending <= 0L && pendingPlay == 0) return
        val row = ListeningRecord(pendingDay, pendingHour, "${song.platform.key}:${song.id}",
            song.title, song.artist, song.platform.key, pending, pendingPlay)
        synchronized(queueLock) { queuedRows.addLast(row) }
        pending = 0L
        pendingPlay = 0
        pendingSong = null
        writer.execute { persistQueuedRows() }
    }

    /** Runs only on the statistics executor. A failed batch is retained for retry. */
    private fun persistQueuedRows() {
        while (true) {
            val batch = synchronized(queueLock) { queuedRows.take(64) }
            if (batch.isEmpty()) return
            try {
                val db = writableDatabase
                db.beginTransaction()
                try {
                    batch.forEach { insert(db, it) }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            } catch (error: Exception) {
                android.util.Log.w("NailongStatistics", "Recording listening time failed; batch queued for retry", error)
                return
            }
            synchronized(queueLock) { repeat(batch.size) { queuedRows.removeFirst() } }
            if (batch.any { it.plays > 0 }) androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot { countedPlays.longValue++ }
        }
    }

    /** Block only the already-off-main backup/statistics caller until queued IO finishes. */
    private fun requireFlushed() {
        persistQueuedRows()
        check(synchronized(queueLock) { queuedRows.isEmpty() }) {
            "听歌记录暂时无法写入本地数据库，请稍后重试"
        }
    }

    fun records(): List<ListeningRecord> = readRecords(false)
    internal fun backupRecords(): List<ListeningRecord> = readRecords(true)

    private fun readRecords(requireComplete: Boolean): List<ListeningRecord> {
        synchronized(this) { flushLocked() }
        return writer.submit<List<ListeningRecord>> {
            requireFlushed()
            val rows = ArrayList<ListeningRecord>()
            val limit = if (requireComplete) 120001 else 120000
            readableDatabase.rawQuery("""SELECT day,hour,track_key,title,artist,platform,millis,plays
                FROM listening ORDER BY day ASC, hour ASC, track_key ASC LIMIT $limit""", null).use { c ->
                while (c.moveToNext()) rows.add(ListeningRecord(c.getString(0), c.getInt(1),
                    c.getString(2), c.getString(3), c.getString(4), c.getString(5),
                    c.getLong(6), c.getInt(7)))
            }
            check(!requireComplete || rows.size <= 120000) { "听歌统计超过现有备份格式上限，旧版本已保留" }
            rows
        }.get()
    }

    fun rowCount(): Int = writer.submit<Int> {
        requireFlushed()
        readableDatabase.rawQuery("SELECT COUNT(*) FROM listening", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }.get()

    /** Preserve backup/preferences atomicity, serialized after pending playback writes. */
    @Synchronized fun restore(records: List<ListeningRecord>, commitOtherData: () -> Boolean) {
        flushLocked()
        writer.submit {
            requireFlushed()
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete("listening", null, null)
                records.forEach { insert(db, it) }
                check(commitOtherData()) { "备份无法写入，原有数据未被修改" }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }.get()
        sessionKey = ""; sessionMillis = 0L; counted = false
        pending = 0L; pendingPlay = 0; pendingSong = null
        lastWasPlaying = false
        lastClock = 0L
    }

    /** Local chart identities for the CurrentMusicX-style record wall; no database migration. */
    fun topListenedTracks(limit: Int = 20): List<MusicTrack> = records()
        .groupBy { it.key }
        .values.asSequence()
        .mapNotNull { rows ->
            val latest = rows.lastOrNull() ?: return@mapNotNull null
            val platform = Platform.entries.firstOrNull { it.key == latest.platform }
                ?: return@mapNotNull null
            val id = latest.key.substringAfter(':', "").takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val plays = rows.sumOf { it.plays.toLong() }
            val listened = rows.sumOf { it.millis }
            Triple(MusicTrack(id, latest.title, latest.artist, platform), plays, listened)
        }
        .sortedWith(compareByDescending<Triple<MusicTrack, Long, Long>> { it.second }
            .thenByDescending { it.third })
        .take(limit.coerceIn(1, 30))
        .map { it.first }
        .toList()

    fun snapshot(all: List<ListeningRecord> = records()): ListeningSnapshot {
        val today = LocalDate.now()
        val thisWeek = today.with(DayOfWeek.MONDAY)
        val thisMonth = today.withDayOfMonth(1)
        fun date(row: ListeningRecord) = runCatching { LocalDate.parse(row.day, format) }.getOrNull()
        val valid = all.mapNotNull { row -> date(row)?.let { it to row } }
        val groups = valid.groupBy { it.first }.mapValues { (_, entries) ->
            ListeningDay(entries.first().first.toString(), entries.sumOf { it.second.millis },
                entries.filter { it.second.plays > 0 }.map { it.second.key }.distinct().size)
        }
        fun days(start: Int) = (start downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            groups[date] ?: ListeningDay(date.toString(), 0, 0)
        }
        val songs = all.groupBy { it.key }.values.map { list ->
            ListeningRank(list.last().title, list.last().artist, list.sumOf { it.millis }, list.sumOf { it.plays })
        }.sortedWith(compareByDescending<ListeningRank> { it.plays }.thenByDescending { it.millis }).take(10)
        val artists = all.groupBy { it.artist.ifBlank { "未知歌手" } }.map { (artist, list) ->
            ListeningRank(artist, "累计听歌时长", list.sumOf { it.millis }, list.sumOf { it.plays })
        }.sortedByDescending { it.millis }.take(10)
        val parts = listOf("清晨 / 上午", "下午", "晚上", "深夜")
        val partMs = LongArray(4)
        all.forEach {
            val part = when (it.hour) { in 5..11 -> 0; in 12..17 -> 1; in 18..23 -> 2; else -> 3 }
            partMs[part] += it.millis
        }
        var streak = 0
        var candidate = if ((groups[today]?.millis ?: 0L) > 0) today else today.minusDays(1)
        while ((groups[candidate]?.millis ?: 0L) > 0 && streak < 30_000) {
            streak++
            candidate = candidate.minusDays(1)
        }
        return ListeningSnapshot(
            today = valid.filter { it.first == today }.sumOf { it.second.millis },
            week = valid.filter { !it.first.isBefore(thisWeek) }.sumOf { it.second.millis },
            month = valid.filter { !it.first.isBefore(thisMonth) }.sumOf { it.second.millis },
            total = all.sumOf { it.millis },
            uniqueSongs = all.filter { it.plays > 0 }.map { it.key }.distinct().size,
            plays = all.sumOf { it.plays }, trend = days(13), calendar = days(111),
            songs = songs, artists = artists,
            dayparts = parts.mapIndexed { i, name -> name to partMs[i] }, streak = streak,
        )
    }
}
