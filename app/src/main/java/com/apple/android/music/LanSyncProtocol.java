package com.apple.android.music;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;

/** Wire protocol v2. Times are monotonic milliseconds in the host's clock domain. */
final class LanSyncProtocol {
    static final int MAGIC = 0x4e4c5032; // NLP2
    static final int HEADER = 32;
    static final int MAX_PAYLOAD = 32768;
    static final int MIN_BUFFER_MS = 180;
    static final int MAX_BUFFER_MS = 800;
    private LanSyncProtocol() {}

    static final class Clock {
        private final ArrayList<double[]> samples = new ArrayList<>();
        private double offset, rtt = -1, jitter;
        synchronized boolean add(double t1, double t2, double t3, double t4) {
            double d = (t4 - t1) - (t3 - t2);
            double o = ((t2 - t1) + (t3 - t4)) / 2;
            if (!Double.isFinite(d) || !Double.isFinite(o) || d < 0 || d > 1500 || t3 < t2 || t4 < t1) return false;
            jitter += (Math.abs(d - (rtt < 0 ? d : rtt)) - jitter) * .125;
            rtt = rtt < 0 ? d : rtt * .8 + d * .2;
            samples.add(new double[]{d, o});
            if (samples.size() > 12) samples.remove(0);
            ArrayList<double[]> sorted = new ArrayList<>(samples);
            sorted.sort(Comparator.comparingDouble(a -> a[0]));
            int n = Math.min(3, sorted.size());
            double estimate = 0;
            for (int i = 0; i < n; i++) estimate += sorted.get(i)[1];
            estimate /= n;
            offset = samples.size() <= 3 ? estimate : offset * .85 + estimate * .15;
            return true;
        }
        synchronized boolean ready() { return samples.size() >= 3; }
        synchronized double offset() { return offset; }
        synchronized double rtt() { return rtt; }
        synchronized int bufferMs() { return delay(rtt, jitter); }
    }

    static int delay(double rtt, double jitter) {
        return (int)Math.max(MIN_BUFFER_MS, Math.min(MAX_BUFFER_MS, 150 + Math.max(0, rtt)*.75 + Math.max(0, jitter)*4));
    }

    static final class Frame {
        final int epoch, sequence, rate, channels;
        final double hostTime;
        final byte[] pcm;
        Frame(int epoch, int sequence, int rate, int channels, double hostTime, byte[] pcm) {
            this.epoch=epoch; this.sequence=sequence; this.rate=rate; this.channels=channels; this.hostTime=hostTime; this.pcm=pcm;
            if (epoch < 0 || sequence < 0 || rate < 8000 || rate > 192000 || channels < 1 || channels > 2 ||
                    !Double.isFinite(hostTime) || pcm.length == 0 || pcm.length > MAX_PAYLOAD || pcm.length % (channels*2) != 0)
                throw new IllegalArgumentException("Invalid PCM frame");
        }
        double durationMs() { return pcm.length * 1000.0 / (rate * channels * 2); }
        byte[] encode() {
            return ByteBuffer.allocate(HEADER + pcm.length).order(ByteOrder.BIG_ENDIAN)
                    .putInt(MAGIC).putInt(epoch).putInt(sequence).putInt(rate).putInt(channels)
                    .putDouble(hostTime).putInt(pcm.length).put(pcm).array();
        }
        static Frame decode(byte[] b) {
            if (b.length < HEADER || b.length > HEADER + MAX_PAYLOAD) throw new IllegalArgumentException("Invalid length");
            ByteBuffer in = ByteBuffer.wrap(b).order(ByteOrder.BIG_ENDIAN);
            if (in.getInt() != MAGIC) throw new IllegalArgumentException("Invalid magic");
            int epoch=in.getInt(), seq=in.getInt(), rate=in.getInt(), channels=in.getInt();
            double stamp=in.getDouble(); int n=in.getInt();
            if (n != in.remaining()) throw new IllegalArgumentException("Invalid payload");
            byte[] pcm=new byte[n]; in.get(pcm);
            return new Frame(epoch,seq,rate,channels,stamp,pcm);
        }
    }
}
