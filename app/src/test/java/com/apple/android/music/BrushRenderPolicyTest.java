package com.apple.android.music;

import org.junit.Test;
import static org.junit.Assert.*;

public class BrushRenderPolicyTest {
    @Test public void controlSurfaceRespondsToArtwork() {
        assertEquals(BrushContrastPolicy.LIGHT_SURFACE, BrushContrastPolicy.surface(0.0));
        assertEquals(BrushContrastPolicy.DARK_SURFACE, BrushContrastPolicy.surface(1.0));
        for (int i=0;i<=1000;i++) {
            int background = BrushContrastPolicy.surface(i / 1000.0);
            assertTrue(BrushContrastPolicy.contrast(background, BrushContrastPolicy.foreground(background)) >= 4.5);
        }
        assertTrue(BrushContrastPolicy.contrast(BrushContrastPolicy.LIGHT_SURFACE, 0xFFAD2549) >= 4.5);
        assertTrue(BrushContrastPolicy.contrast(BrushContrastPolicy.DARK_SURFACE, 0xFFFF91A4) >= 4.5);
    }

    @Test public void cropAndGradientMatchTheBackdrop() {
        assertEquals(0, BrushContrastPolicy.sourceCoordinate(0, 100, 100));
        assertEquals(99, BrushContrastPolicy.sourceCoordinate(1, 100, 100));
        assertEquals(25, BrushContrastPolicy.sourceCoordinate(0, 100, 50));
        assertEquals(75, BrushContrastPolicy.sourceCoordinate(1, 100, 50));
        assertEquals(101.0/255.0, BrushContrastPolicy.shade(0), 0.000001);
        assertEquals(8.0/255.0, BrushContrastPolicy.shade(.35), 0.000001);
        assertEquals(85.0/255.0, BrushContrastPolicy.shade(.65), 0.000001);
        assertEquals(233.0/255.0, BrushContrastPolicy.shade(1), 0.000001);
        assertTrue(BrushContrastPolicy.luminance(BrushContrastPolicy.shaded(0xFFFFFFFF, .95))
            < BrushContrastPolicy.luminance(BrushContrastPolicy.shaded(0xFFFFFFFF, .35)));
    }

    @Test public void heavyCaptureOnlyRunsWhenVisibleAndSettled() {
        for(boolean visible : new boolean[]{false,true})
            for(boolean live : new boolean[]{false,true})
                for(boolean settled : new boolean[]{false,true})
                    assertEquals(visible && (!live || settled),
                        GlassRenderPolicy.liveCapture(visible, live, settled));
    }
}
