package com.termux.ui.wine.artwork;

import java.util.Random;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArtworkCropGeometryTest {
    @Test public void originalAspectIncludesEverySourcePixelInPortraitAndLandscapePreviews() {
        for(int[] size:new int[][]{{1600,900},{900,1600},{512,512},{1,1600},{1600,1}}) {
            for(int[] view:new int[][]{{360,600},{800,200}}) {
                ArtworkCropGeometry g=new ArtworkCropGeometry(size[0],size[1]);
                g.layout(view[0],view[1],size[0]/(float)size[1],null);
                assertArrayEquals(new int[]{0,0,size[0],size[1]},g.pixels());
            }
        }
    }

    @Test public void cardCropMatchesItsPreviewAndCanPanToBothImageEdges() {
        ArtworkCropGeometry g=new ArtworkCropGeometry(1200,800);
        g.layout(600,400,1,null);
        assertArrayEquals(new int[]{200,0,1000,800},g.pixels());
        g.pan(10000,10000);
        assertArrayEquals(new int[]{0,0,800,800},g.pixels());
        g.pan(-20000,-20000);
        assertArrayEquals(new int[]{400,0,1200,800},g.pixels());
    }

    @Test public void pinchAnchorsTheSourcePixelUnderTheFingerAndLimitsZoom() {
        ArtworkCropGeometry g=new ArtworkCropGeometry(1000,1000);
        g.layout(400,400,1,null);
        float x=(g.left+g.right)/2,y=(g.top+g.bottom)/2;
        float sourceX=(x-g.offsetX)/g.scale,sourceY=(y-g.offsetY)/g.scale;
        g.zoom(2,x,y);
        assertEquals(sourceX,(x-g.offsetX)/g.scale,.01);
        assertEquals(sourceY,(y-g.offsetY)/g.scale,.01);
        assertEquals(500,g.pixels()[2]-g.pixels()[0]);
        g.zoom(.00001f,x,y);
        assertArrayEquals(new int[]{0,0,1000,1000},g.pixels());
    }

    @Test public void normalizedSelectionSurvivesPreviewRecreation() {
        ArtworkCropGeometry first=new ArtworkCropGeometry(1600,900);
        first.layout(400,600,1.5f,null);first.zoom(3,200,300);first.pan(40,-25);
        float[] selection=first.selection();
        ArtworkCropGeometry restored=new ArtworkCropGeometry(1600,900);
        restored.layout(900,250,1.5f,selection);
        assertArrayEquals(first.pixels(),restored.pixels());
    }

    @Test public void freeCornerResizeExportsOnlySelectedPixels() {
        ArtworkCropGeometry g=new ArtworkCropGeometry(1000,600);
        g.layout(800,600,0,null);
        float right=g.right,bottom=g.bottom;
        g.resizeCorner(0,(g.left+g.right)/2,(g.top+g.bottom)/2,1);
        assertEquals(right,g.right,0);assertEquals(bottom,g.bottom,0);
        assertArrayEquals(new int[]{500,300,1000,600},g.pixels());
        float[] selected=g.selection();
        g.layout(400,800,0,selected);
        assertArrayEquals(new int[]{500,300,1000,600},g.pixels());
    }

    @Test public void arbitraryGesturesKeepNonemptyCropInsideTheSource() {
        Random random=new Random(8301);
        for(int[] size:new int[][]{{1,1},{1,1600},{1600,1},{1600,900},{300,1200}}) {
            ArtworkCropGeometry g=new ArtworkCropGeometry(size[0],size[1]);g.layout(400,600,0,null);
            for(int i=0;i<400;i++) {
                g.zoom(.2f+random.nextFloat()*4,random.nextFloat()*400,random.nextFloat()*600);
                g.pan(random.nextFloat()*800-400,random.nextFloat()*1200-600);
                g.resizeCorner(i%4,random.nextFloat()*400,random.nextFloat()*600,1);
                int[] p=g.pixels();
                assertTrue(p[0]>=0 && p[1]>=0 && p[2]<=size[0] && p[3]<=size[1]);
                assertTrue(p[2]>p[0] && p[3]>p[1]);
            }
        }
    }

    @Test public void malformedRestoreCannotIntroduceNaNOrAnEmptyCrop() {
        for(float[] selection:new float[][]{{}, {0,0,0,0}, {0,Float.NaN,1,1}, {-1,0,1,1}}) {
            ArtworkCropGeometry g=new ArtworkCropGeometry(100,80);
            g.layout(400,600,0,selection);
            assertArrayEquals(new int[]{0,0,100,80},g.pixels());
        }
    }
}
