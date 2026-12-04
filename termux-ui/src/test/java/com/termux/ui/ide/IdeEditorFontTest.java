package com.termux.ui.ide;

import android.graphics.Typeface;
import java.io.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeEditorFontTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    @Test public void missingEmptyTruncatedAndNonFontDataFallBackToMonospace() throws Exception {
        File file = new File(temporary.getRoot(), "font.ttf");
        assertSame(Typeface.MONOSPACE, load(file, true));
        for (byte[] bytes : new byte[][]{new byte[0], new byte[]{0,1,0,0}, "not a font at all".getBytes("UTF-8")}) {
            try (FileOutputStream out = new FileOutputStream(file)) { out.write(bytes); }
            assertSame(Typeface.MONOSPACE, load(file, true));
        }
        assertSame(Typeface.MONOSPACE, load(temporary.getRoot(), true));
    }
    @Test public void disabledAndOversizeFontsNeverEnterTheNativeLoader() throws Exception {
        File file = temporary.newFile("font.ttf");
        try (RandomAccessFile out = new RandomAccessFile(file, "rw")) {
            out.writeInt(0x00010000); out.setLength(8L * 1024 * 1024 + 1);
        }
        assertSame(Typeface.MONOSPACE, load(file, true));
        assertSame(Typeface.MONOSPACE, load(file, false));
    }
    private Typeface load(File file, boolean enabled) { return IdeEditorFont.load(file, new File(temporary.getRoot(), "cache"), enabled); }
}
