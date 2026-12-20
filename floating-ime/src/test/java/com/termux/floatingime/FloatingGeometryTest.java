package com.termux.floatingime;

import org.junit.Test;
import java.util.Random;
import static org.junit.Assert.*;

public class FloatingGeometryTest {
    @Test public void staysInsideSafeBoundsForRandomLayouts(){
        Random random=new Random(6441);
        for(int i=0;i<10000;i++){
            int w=1+random.nextInt(4000),h=1+random.nextInt(3000);
            FloatingGeometry.Box b=FloatingGeometry.place(31,45,w,h,.5f+random.nextFloat()*4,random.nextBoolean(),random.nextBoolean(),random.nextFloat()*4-1,random.nextFloat()*4-1,random.nextFloat()*4-1,random.nextFloat()*4-1);
            assertTrue(b.x>=31);assertTrue(b.y>=45);assertTrue(b.width>0);assertTrue(b.height>0);assertTrue(b.x+b.width<=31+w);assertTrue(b.y+b.height<=45+h);
        }
    }
    @Test public void normalizedPositionPreservesRelativePlacementAfterRotation(){
        FloatingGeometry.Box first=FloatingGeometry.place(0,0,1000,600,1,true,false,.7f,.4f,.5f,.5f);
        float x=FloatingGeometry.fraction(first.x,0,1000-first.width),y=FloatingGeometry.fraction(first.y,0,600-first.height);
        FloatingGeometry.Box rotated=FloatingGeometry.place(0,0,600,1000,1,true,false,x,y,.5f,.5f);
        assertEquals(.7f,FloatingGeometry.fraction(rotated.x,0,600-rotated.width),.004f);assertEquals(.4f,FloatingGeometry.fraction(rotated.y,0,1000-rotated.height),.004f);
    }
    @Test public void dockAndCollapseHavePreciseBoundaries(){
        FloatingGeometry.Box dock=FloatingGeometry.place(5,9,800,400,1,false,false,.3f,.3f,.5f,.7f);
        assertEquals(5,dock.x);assertEquals(800,dock.width);assertEquals(409,dock.y+dock.height);
        FloatingGeometry.Box small=FloatingGeometry.place(5,9,800,400,1,true,true,1,1,.9f,.9f);
        assertEquals(292,small.width);assertEquals(40,small.height);assertEquals(805,small.x+small.width);
    }
    @Test public void invalidPreferencesCannotEscapeWindow(){
        FloatingGeometry.Box box=FloatingGeometry.place(0,0,20,10,3,true,false,Float.NaN,Float.POSITIVE_INFINITY,-5,Float.NaN);
        assertEquals(20,box.width);assertEquals(10,box.height);assertEquals(0,box.x);assertEquals(0,box.y);
    }
    @Test public void contentHeightStaysCompactOnTallScreensAndAllowsManualResizingBelowThirtyPercent(){
        FloatingGeometry.Box automatic=FloatingGeometry.place(0,0,411,900,1,true,false,.5f,1,.92f,0,260,167);
        assertEquals(260,automatic.height);assertEquals(900,automatic.y+automatic.height);
        FloatingGeometry.Box manual=FloatingGeometry.place(0,0,411,900,1,true,false,.5f,1,.92f,.2f,260,167);
        assertEquals(180,manual.height);
        FloatingGeometry.Box minimum=FloatingGeometry.place(0,0,411,900,1,true,false,.5f,1,.92f,.1f,260,167);
        assertEquals(167,minimum.height);
        FloatingGeometry.Box physical=FloatingGeometry.place(0,84,1440,3000,3.5f,true,false,.5f,1,.92f,0,910,585);
        assertEquals(910,physical.height);assertEquals(3084,physical.y+physical.height);
    }
}
