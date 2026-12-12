package com.apple.android.music;
public class Actions16PolicySelfTest {
    static void expect(boolean ok,String label) {
        if(!ok) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        for(boolean visible:new boolean[]{false,true})
            for(boolean enabled:new boolean[]{false,true})
                for(boolean scrolling:new boolean[]{false,true})
                    expect(GlassRenderPolicy.liveCapture(visible,enabled)==(visible&&enabled),"live capture independent of scrolling="+scrolling);
        DialogPanePolicy.Pane left=DialogPanePolicy.select(2400,1800,true,1200,0,1220,1800);
        expect(left.right<=1200 && left.width()==1200 && left.height()==1800,"book left hinge safe");
        DialogPanePolicy.Pane right=DialogPanePolicy.select(2400,1800,true,800,0,820,1800);
        expect(right.left==820 && right.width()==1580 && right.centerX()==1610,"book right wider pane");
        DialogPanePolicy.Pane top=DialogPanePolicy.select(1800,2400,false,0,1200,1800,1230);
        expect(top.bottom==1200 && top.centerY()==600,"tabletop upper");
        DialogPanePolicy.Pane bottom=DialogPanePolicy.select(1800,2400,false,0,700,1800,730);
        expect(bottom.top==730 && bottom.height()==1670,"tabletop lower larger");
        DialogPanePolicy.Pane clipped=DialogPanePolicy.select(1000,800,true,-100,0,30,800);
        expect(clipped.left==30 && clipped.right==1000,"hinge clipped to window");
        System.out.println("PASS gesture-independent material, book/tabletop pane geometry, clipped hinge");
    }
}
