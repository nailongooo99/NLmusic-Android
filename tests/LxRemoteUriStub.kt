package android.net
class Uri private constructor(private val source: java.net.URI) {
    val path: String? get() = source.path
    companion object { fun parse(value: String): Uri = Uri(java.net.URI(value)) }
}
