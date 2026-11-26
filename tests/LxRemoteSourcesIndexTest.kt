package com.apple.android.music

fun main() {
    val markdown = """
        # Music sources
        [My source](https://cdn.music.example/source.js)
        - https://cdn.music.example/source.js
        - https://cdn.music.example/music.js?version=2
        - https://bad.music.example/text.txt
        - http://bad.music.example/unsafe.js
        - https://localhost/private.js
    """.trimIndent()
    val actual = RemoteSources.parseIndex(markdown)
    check(actual == listOf("https://cdn.music.example/source.js", "https://cdn.music.example/music.js?version=2")) { actual }
    check(RemoteSources.parseIndex("<html>Error 403</html>").isEmpty())
    check(RemoteSources.parseIndex("https://cdn.music.example/ok.js\nhttps://cdn.music.example/ok.js")
        == listOf("https://cdn.music.example/ok.js"))
    check(!RemoteSources.isValidJsUrl("https://cdn.music.example/old.txt"))
    check(!RemoteSources.isValidJsUrl("http://cdn.music.example/valid.js"))
    println("PASS Kotlin cloud source index: Markdown, raw URLs, query, dedup, HTML/error rejection, HTTPS-only source JS")
}
