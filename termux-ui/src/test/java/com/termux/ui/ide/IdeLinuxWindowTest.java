package com.termux.ui.ide;

import org.junit.Test;
import static org.junit.Assert.*;

public class IdeLinuxWindowTest {
    @Test public void rejectsMalformedAndExcessiveDisplayGeometry() {
        for(String value:new String[]{null,"","0x480","-1x480","640x0","640x480\n999x999","9999x9999","640x480;id","640x480x24"})
            assertNull(value,IdeLinuxWindow.parse(value));
        assertArrayEquals(new int[]{900,600},IdeLinuxWindow.parse("900x600\n"));
    }
    @Test public void fitsNarrowPortraitLandscapeAndKeyboardBoundsWithoutDistortion() {
        assertArrayEquals(new int[]{320,240},IdeLinuxWindow.fit(640,480,320,700));
        assertArrayEquals(new int[]{200,150},IdeLinuxWindow.fit(640,480,700,150));
        assertArrayEquals(new int[]{640,480},IdeLinuxWindow.fit(640,480,1200,900));
        int[] tiny=IdeLinuxWindow.fit(4096,8,1,1);assertArrayEquals(new int[]{1,1},tiny);
    }
}
