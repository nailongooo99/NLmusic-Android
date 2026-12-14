package com.apple.android.music

internal object AccountArchivePolicy {
    fun <P, T> plan(
        archive: Map<Pair<P, String>, T>, provider: P,
        previous: T?, previousId: String?, nextId: String, maxAccounts: Int
    ): Map<Pair<P, String>, T> {
        require(nextId.isNotBlank() && nextId != "0" && maxAccounts > 0)
        val result = LinkedHashMap(archive)
        result.remove(provider to nextId)
        if (previous != null && !previousId.isNullOrBlank() && previousId != "0" && previousId != nextId)
            result[provider to previousId] = previous
        require(result.keys.count { it.first == provider } < maxAccounts) {
            "该平台最多保存 $maxAccounts 个账号，请先删除不用的账号"
        }
        return result
    }
}

internal object UiStyleMigrationPolicy {
    fun resolve(current: String, migrated: Boolean): String =
        if (migrated && (current == "iOS液态玻璃" || current == "iOS液态玻璃（试验性）"))
            "iOS液态玻璃" else "ColorOS流体"
}
