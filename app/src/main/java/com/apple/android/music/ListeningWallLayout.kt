package com.apple.android.music

internal enum class ListeningWallLayout(val label: String) { MOSAIC("错落拼贴"), GRID("经典方格") }
internal data class WallTile(val x: Float, val y: Float, val side: Float)
internal object WallTiles {
    const val WIDTH = 6f
    fun build(count: Int, layout: ListeningWallLayout): List<WallTile> {
        val total = count.coerceIn(0, 15)
        if (total == 0) return emptyList()
        val tiles = mutableListOf<WallTile>()
        var y = 0f
        if (layout == ListeningWallLayout.MOSAIC && total >= 3) {
            tiles += WallTile(0f, 0f, 4f)
            tiles += WallTile(4f, 0f, 2f)
            tiles += WallTile(4f, 2f, 2f)
            y = 4f
        }
        var row = 0
        while (tiles.size < total) {
            val remaining = total - tiles.size
            val desired = if (layout == ListeningWallLayout.MOSAIC && row % 2 == 1) 2 else 3
            val columns = minOf(remaining, desired)
            val side = WIDTH / columns
            repeat(columns) { col -> tiles += WallTile(col * side, y, side) }
            y += side
            row++
        }
        return tiles
    }
    fun height(tiles: List<WallTile>) = tiles.maxOfOrNull { it.y + it.side } ?: WIDTH
}
