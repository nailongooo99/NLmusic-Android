package com.apple.android.music

/** LX user API / CurrentMusicX provider-priority pattern.
 * Preferences are applied per requested quality; health hints never move a source
 * ahead of the user-selected group. URLs shared by both groups are tried once.
 */
enum class SourceRunMode(val label: String) {
    CUSTOM_ONLY("全部采用用户自定义音源"),
    CLOUD_FIRST("优先采用云端音源、云端音源不可用时采用用户自定义音源"),
    CUSTOM_FIRST("优先采用用户自定义音源、云端音源不可用时采用云端音源");

    companion object {
        fun fromStored(value: String): SourceRunMode =
            entries.firstOrNull { it.name == value } ?: CLOUD_FIRST
    }

    internal fun groups(hasCustom: Boolean): List<Boolean> =
        if (!hasCustom) listOf(true) else when (this) {
            CUSTOM_ONLY -> listOf(false)
            CLOUD_FIRST -> listOf(true, false)
            CUSTOM_FIRST -> listOf(false, true)
        }

    internal fun ordered(
        custom: List<String>, cloud: List<String>, preferred: String? = null,
        cooling: Set<String> = emptySet(),
    ): List<String> {
        fun within(group: List<String>): List<String> = group.distinct().sortedWith(
            compareBy<String> { it in cooling }.thenBy { it != preferred })
        return groups(custom.isNotEmpty()).flatMap { isCloud ->
            within(if (isCloud) cloud else custom)
        }.distinct()
    }
}
