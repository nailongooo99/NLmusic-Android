package com.apple.android.music;

/** Quality labels reflect the returned representation, not the requested one. */
final class BilibiliAudioPolicy {
    static String quality(int id, String codec, boolean lossless, boolean spatial) {
        String c = codec == null ? "" : codec.toLowerCase(java.util.Locale.ROOT);
        if (lossless || id == 30251 || c.contains("flac")) return "flac";
        if (spatial || id == 30250 || id == 30255 || c.contains("ec-3")) return "atmos";
        if (id == 30280) return "192k";
        if (id == 30216) return "64k";
        return "128k";
    }
    static int rank(String tier) {
        return switch (tier) {
            case "atmos", "atmos_plus", "master" -> 5;
            case "flac", "flac24bit" -> 4;
            case "320k", "192k", "exhigh" -> 3;
            case "128k" -> 2;
            case "64k" -> 1;
            default -> 0;
        };
    }
    static boolean eligible(String actual, String requested, boolean exact) {
        if (actual.equals("atmos")) return requested.equals("atmos") || requested.equals("atmos_plus");
        if (exact) return actual.equals(requested);
        if (requested.equals("highest") || requested.equals("atmos") || requested.equals("atmos_plus")) return true;
        return rank(actual) > 0 && rank(actual) <= rank(requested);
    }
}
