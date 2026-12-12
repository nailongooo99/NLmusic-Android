package com.apple.android.music;

import java.util.ArrayDeque;
import java.util.Locale;

/**
 * In-memory, bounded troubleshooting record. Only enums, numeric error codes and
 * elapsed durations can enter this trace. No URL, response body, QR code, cookie,
 * token, user identifier, device identifier or exception message is retained.
 */
final class QishuiLoginTrace {
    enum Stage {
        QR_REQUEST, QR_RESPONSE, QR_READY, POLL_RESPONSE,
        VERIFICATION_READY, VERIFICATION_UNAVAILABLE, VERIFICATION_RETURN,
        CONFIRMATION_REPORTED, SESSION_NOT_ISSUED, PROFILE_CHECK, PROFILE_OK,
        LOCAL_SAVE_STARTED, LOCAL_SAVE_FAILED, SIGNER_DEFERRED, SAVED, REJECTED, EXPIRED, CANCELLED, NETWORK_FAILURE, INVALID_RESPONSE, LOCAL_FAILURE
    }
    enum Status { NONE, WAITING, SCANNED, CONFIRMED, EXPIRED, OTHER }
    private static final int LIMIT = 32;
    private final long start;
    private final ArrayDeque<String> events = new ArrayDeque<>();
    private int polls;
    private int omitted;
    private boolean scanReported;
    private boolean confirmationReported;
    private boolean profileVerified;

    QishuiLoginTrace(long now) { start = now; }

    static Status status(String value) {
        if (value == null || value.isBlank()) return Status.NONE;
        switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "new": case "unscanned": case "0": case "waiting": return Status.WAITING;
            case "1": case "2": case "scanned": case "scaned": return Status.SCANNED;
            case "3": case "confirmed": case "success": case "confirm": return Status.CONFIRMED;
            case "expired": case "expire": case "cancelled": case "canceled": case "timeout": case "-1": return Status.EXPIRED;
            default: return Status.OTHER;
        }
    }

    /** A present but malformed numeric field is not equivalent to a success code. */
    static Integer errorCode(Object value) {
        if (value instanceof Number) {
            double number = ((Number)value).doubleValue();
            if (!Double.isFinite(number) || number != Math.rint(number) ||
                number < Integer.MIN_VALUE || number > Integer.MAX_VALUE) return null;
            return (int)number;
        }
        if (!(value instanceof String)) return null;
        String text = value.toString();
        if (text.length() > 11 || !text.matches("-?[0-9]{1,10}")) return null;
        try { return Integer.valueOf(text); }
        catch (NumberFormatException invalid) { return null; }
    }

    synchronized void add(Stage stage, long now) {
        add(stage, now, 0, Status.NONE);
    }

    synchronized void add(Stage stage, long now, int code, Status status) {
        if (stage == null || status == null) throw new IllegalArgumentException("Missing trace stage");
        if (stage == Stage.POLL_RESPONSE) {
            polls++;
            if (status == Status.SCANNED || status == Status.CONFIRMED) scanReported = true;
        }
        if (stage == Stage.CONFIRMATION_REPORTED) confirmationReported = true;
        if (stage == Stage.PROFILE_OK) profileVerified = true;
        if (events.size() == LIMIT) {
            events.removeFirst();
            omitted++;
        }
        long elapsed = Math.max(0L, now - start);
        events.addLast("+" + elapsed + "ms " + stage.name() +
            (code != 0 ? " code=" + code : "") +
            (status != Status.NONE ? " status=" + status.name() : ""));
    }

    synchronized void finish(long now) {
        String last = events.peekLast();
        if (last == null || !(last.contains(" SAVED") || last.contains(" REJECTED") ||
            last.contains(" EXPIRED") || last.contains(" CANCELLED") ||
            last.contains(" NETWORK_FAILURE") || last.contains(" INVALID_RESPONSE") ||
            last.contains(" VERIFICATION_UNAVAILABLE") || last.contains(" LOCAL_FAILURE") || last.contains(" LOCAL_SAVE_FAILED")))
            add(Stage.LOCAL_FAILURE, now);
    }

    synchronized String summary() {
        StringBuilder out = new StringBuilder("NailongMusic Qishui diagnostic v1\n")
            .append("pollResponses=").append(polls)
            .append(" scanReported=").append(scanReported)
            .append(" confirmationReported=").append(confirmationReported)
            .append(" profileVerified=").append(profileVerified)
            .append('\n').append("omittedEvents=").append(omitted).append('\n');
        for (String event : events) out.append(event).append('\n');
        return out.toString();
    }
}
