package android.content
open class Context {
    val applicationContext: Context get() = this
    fun getSharedPreferences(name: String, mode: Int): SharedPreferences = SharedPreferences()
    companion object { const val MODE_PRIVATE = 0 }
}
class SharedPreferences {
    fun getString(key: String, fallback: String?): String? = fallback
    fun edit(): Editor = Editor()
    class Editor {
        fun putString(key: String, value: String) = this
        fun apply() {}
    }
}
