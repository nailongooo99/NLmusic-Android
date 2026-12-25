package com.apple.android.music;
import java.util.Arrays;
public class LanSyncSelfTest {
    private static void check(boolean ok, String msg) { if (!ok) throw new AssertionError(msg); }
    public static void main(String[] args) {
        LanSyncProtocol.Clock c = new LanSyncProtocol.Clock();
        for (int i=0;i<3;i++) check(c.add(i*1000, i*1000+520, i*1000+521, i*1000+41), "valid clock");
        check(c.ready() && Math.abs(c.offset()-500)<.01 && Math.abs(c.rtt()-40)<.01, "four timestamps");
        check(!c.add(0,10,90,20), "negative RTT");
        check(!c.add(0,10,9,20), "reversed host clock");
        check(!c.add(0,10,10,3000), "outlier");
        c.add(4000,4600,4601,4201);
        check(Math.abs(c.offset()-500)<1, "low delay sample preference");
        check(LanSyncProtocol.delay(0,0)==180 && LanSyncProtocol.delay(1500,1000)==800,"bounded jitter buffer");
        byte[] p = new byte[3840]; Arrays.fill(p,(byte)31);
        LanSyncProtocol.Frame f = new LanSyncProtocol.Frame(2,3,48000,2,12345.25,p);
        LanSyncProtocol.Frame g = LanSyncProtocol.Frame.decode(f.encode());
        check(g.epoch==2 && g.sequence==3 && g.rate==48000 && g.channels==2 && g.hostTime==12345.25 &&
            g.durationMs()==20 && Arrays.equals(g.pcm,p),"PCM frame roundtrip");
        byte[] invalid = f.encode(); invalid[0]=0;
        for(byte[] b : new byte[][]{invalid,new byte[31],Arrays.copyOf(f.encode(),f.encode().length-1)}) {
            try { LanSyncProtocol.Frame.decode(b); throw new AssertionError("accepted malformed data"); }
            catch(IllegalArgumentException expected) {}
        }
        System.out.println("PASS four-timestamp clock, RTT outliers, buffer bounds, PCM wire format");
    }
}
