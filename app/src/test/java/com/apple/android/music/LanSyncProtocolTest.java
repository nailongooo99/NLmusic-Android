package com.apple.android.music;
import org.junit.Test;
import static org.junit.Assert.*;
public class LanSyncProtocolTest {
    @Test public void clockAndWire() {
        LanSyncProtocol.Clock clock = new LanSyncProtocol.Clock();
        for (int i=0;i<3;i++) assertTrue(clock.add(1000+i*100, 1120+i*100, 1121+i*100, 1041+i*100));
        assertTrue(clock.ready()); assertEquals(100,clock.offset(),.001);
        assertEquals(40,clock.rtt(),.001);
        assertFalse(clock.add(100,30,80,120));
        assertEquals(180,LanSyncProtocol.delay(0,0));
        assertEquals(800,LanSyncProtocol.delay(1500,1000));
        byte[] pcm = new byte[3840];
        LanSyncProtocol.Frame input=new LanSyncProtocol.Frame(4,8,48000,2,5000.5,pcm);
        LanSyncProtocol.Frame output=LanSyncProtocol.Frame.decode(input.encode());
        assertEquals(20,output.durationMs(),.001);
        assertEquals(4,output.epoch); assertEquals(8,output.sequence);
        assertEquals(5000.5,output.hostTime,.001); assertArrayEquals(pcm,output.pcm);
        try { LanSyncProtocol.Frame.decode(new byte[31]); fail("Truncated frame"); } catch(IllegalArgumentException expected) { }
    }
}
