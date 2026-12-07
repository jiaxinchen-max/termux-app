package com.termux.ui.ide;

import com.termux.x11.EmbeddedViewport;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeEmbeddedGeometryTest {
    @Test public void nativeSizeViewportReachesEveryEdgeWithoutChangingGuestResolution() {
        EmbeddedViewport v = new EmbeddedViewport();v.source(1200,900);v.resize(300,200);
        assertEquals(1200,v.drawWidth());assertEquals(900,v.drawHeight());
        v.scroll(5000,5000);assertEquals(-900,v.left());assertEquals(-700,v.top());
        assertEquals(1200,v.sourceWidth);assertEquals(900,v.sourceHeight);
        assertEquals(1200,v.drawWidth()+v.left()+v.offsetX);
        v.resize(1000,800);assertEquals(200,v.offsetX);assertEquals(100,v.offsetY);
    }
    @Test public void fitCentersTheWholeCanvasAndRemovesScrollRange() {
        EmbeddedViewport v = new EmbeddedViewport();v.source(800,400);v.resize(300,300);v.scroll(250,50);
        v.fit=true;v.resize(300,300);
        assertEquals(300,v.drawWidth());assertEquals(150,v.drawHeight());
        assertEquals(75,v.top());assertEquals(0,v.left());assertEquals(0,v.offsetX);assertEquals(0,v.offsetY);
        v.fit=false;v.resize(300,300);assertEquals(800,v.drawWidth());assertEquals(400,v.drawHeight());
    }
    @Test public void smallerCanvasCentersAndRejectsNegativeOffsets() {
        EmbeddedViewport v=new EmbeddedViewport();v.source(100,80);v.resize(300,200);v.scroll(-100,800);
        assertEquals(100,v.left());assertEquals(60,v.top());assertEquals(0,v.offsetY);
        v.resize(0,0);assertTrue(v.drawWidth()>0);assertTrue(Float.isFinite(v.scale()));
    }
    @Test public void imeMovesAnOccludedInputRowOnlyAsFarAsNeeded() {
        assertEquals(0,IdeImeGeometry.pan(100,120,24,500,20),0);
        assertEquals(-240,IdeImeGeometry.pan(700,720,24,500,20),0);
        assertEquals(120,720+IdeImeGeometry.pan(700,720,24,140,20),0);
        assertEquals(0,IdeImeGeometry.pan(30,50,24,24,20),0);
    }
    @Test public void repeatedImeUpdatesUseOriginalGeometryAndHideRemovesOnlyAutomaticOffset() {
        float baseTop=700,baseBottom=720;
        float first=IdeImeGeometry.pan(baseTop,baseBottom,24,500,20);
        float displayedBottom=baseBottom+first;
        assertEquals(480,displayedBottom,0);
        assertEquals(first,IdeImeGeometry.pan(baseTop,baseBottom,24,500,20),0);
        assertEquals(-140,IdeImeGeometry.pan(baseTop-100,baseBottom-100,24,500,20),0);
        assertEquals(0,IdeImeGeometry.pan(baseTop,baseBottom,24,1000,20),0);
    }
}
