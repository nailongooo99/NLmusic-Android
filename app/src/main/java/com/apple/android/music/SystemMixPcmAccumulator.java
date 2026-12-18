package com.apple.android.music;

import java.util.Arrays;

/** Convert overlapping Visualizer waveform snapshots into bounded mono PCM.
 * Uses a rolling fingerprint for candidate overlaps, verified byte-for-byte,
 * and a fractional box average to resample to 8 kHz. */
final class SystemMixPcmAccumulator {
    private static final int OUTPUT_RATE = 8000;
    private static final long BASE = 257;
    private final int inputRate;
    private final short[] output = new short[96_000];
    private byte[] previous = new byte[0];
    private int size, phase;
    private long weighted;
    private boolean signal;
    private float lastLevel;
    SystemMixPcmAccumulator(int inputRate) {
        if (inputRate < 8000 || inputRate > 384000) throw new IllegalArgumentException("sample rate");
        this.inputRate = inputRate;
    }
    int getSize() { return size; }
    boolean getFull() { return size == output.length; }
    boolean getHasSignal() { return signal; }
    float getLastLevel() { return lastLevel; }
    private static int sample(byte b) { return b & 255; }
    private int overlap(byte[] frame) {
        int limit = Math.min(previous.length, frame.length);
        long left = 0, right = 0, power = 1;
        int best = 0;
        for (int length = 1; length <= limit; length++) {
            left = sample(previous[previous.length - length]) * power + left;
            right = right * BASE + sample(frame[length - 1]);
            power *= BASE;
            if (left == right) {
                boolean same = true;
                for (int j = 0; j < length; j++) {
                    if (previous[previous.length - length + j] != frame[j]) { same = false; break; }
                }
                if (same) best = length;
            }
        }
        return best;
    }
    int appendSnapshot(byte[] frame) {
        if (frame.length == 0 || getFull() || Arrays.equals(previous, frame)) return 0;
        int before = size, peak = 0;
        int start = overlap(frame);
        for (int i = start; i < frame.length && !getFull(); i++) {
            int value = (sample(frame[i]) - 128) << 8;
            peak = Math.max(peak, Math.abs(value));
            signal |= value != 0;
            int ticks = OUTPUT_RATE;
            while (ticks > 0 && !getFull()) {
                int n = Math.min(ticks, inputRate - phase);
                weighted += (long) value * n;
                phase += n;
                ticks -= n;
                if (phase == inputRate) {
                    output[size++] = (short)(weighted / inputRate);
                    phase = 0;
                    weighted = 0;
                }
            }
        }
        lastLevel = peak / 32768f;
        Arrays.fill(previous, (byte)0);
        previous = frame.clone();
        return size - before;
    }
    short[] copyPcm() { return Arrays.copyOf(output, size); }
    void clear() {
        Arrays.fill(output, (short)0);
        Arrays.fill(previous, (byte)0);
        previous = new byte[0];
        size = phase = 0;
        weighted = 0;
        signal = false;
        lastLevel = 0;
    }
}
