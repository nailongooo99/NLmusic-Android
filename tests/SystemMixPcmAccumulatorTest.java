package com.apple.android.music;
public final class SystemMixPcmAccumulatorTest {
    public static void main(String[] args) {
        SystemMixPcmAccumulator pcm = new SystemMixPcmAccumulator(8000);
        byte[] first = {(byte)128,(byte)130,(byte)140,(byte)150};
        byte[] next = {(byte)140,(byte)150,(byte)160,(byte)170};
        if (pcm.appendSnapshot(first) != 4 || pcm.appendSnapshot(first) != 0 ||
            pcm.appendSnapshot(next) != 2 || pcm.getSize() != 6 || !pcm.getHasSignal())
            throw new AssertionError("overlap");
        if (pcm.copyPcm()[5] != (170-128)*256) throw new AssertionError("sample");
        pcm.clear();
        if (pcm.getSize() != 0 || pcm.getHasSignal()) throw new AssertionError("clear");
        SystemMixPcmAccumulator down = new SystemMixPcmAccumulator(48000);
        byte[] six = {(byte)129,(byte)130,(byte)131,(byte)132,(byte)133,(byte)134};
        if (down.appendSnapshot(six) != 1 || down.copyPcm()[0] != 896)
            throw new AssertionError("resampling");
        System.out.println("PASS system mix overlap, resampling and cleanup");
    }
}
