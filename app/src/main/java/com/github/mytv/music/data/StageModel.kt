package com.github.mytv.music.data

/** Only the renderer-facing metadata is imported; no provider credentials or audio URLs. */
data class Song(val name: String, val artist: String, val cover: String)
enum class LyricSubline { Translation, Romanization, Both }
