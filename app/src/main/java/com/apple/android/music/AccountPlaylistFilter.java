package com.apple.android.music;

/** Filter the existing account playlist snapshot; never changes account ownership or login state. */
final class AccountPlaylistFilter {
    private AccountPlaylistFilter() {}
    static boolean matches(String selected, String platform) {
        return "all".equals(selected) || (selected != null && selected.equals(platform));
    }
}
