package com.apple.android.music;

/** An authenticated catalog response is not proof that its model is a full stream. */
final class QishuiClearGrantPolicy {
    private QishuiClearGrantPolicy() {}
    static boolean isPreviewModel(String modelVid, String previewVid, String trackVid) {
        return !modelVid.isBlank() && !previewVid.isBlank() &&
                modelVid.equals(previewVid) && !trackVid.equals(previewVid);
    }
}
