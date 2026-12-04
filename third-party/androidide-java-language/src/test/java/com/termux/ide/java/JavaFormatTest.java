package com.termux.ide.java;

import com.google.googlejavaformat.java.Formatter;
import com.google.googlejavaformat.java.FormatterException;
import org.junit.Test;
import static org.junit.Assert.*;

public class JavaFormatTest {
    @Test public void originalFormatterKeepsCommentsAndLiteralsAndIsIdempotent() throws Exception {
        String original = "class Demo{ /* keep me */ String text=\"a { b }\";int f(int x){return x+1;}}";
        Formatter formatter = new Formatter(); String formatted = formatter.formatSource(original);
        assertTrue(formatted.contains("/* keep me */")); assertTrue(formatted.contains("\"a { b }\""));
        assertTrue(formatted.contains("return x + 1;"));
        assertEquals(formatted, formatter.formatSource(formatted));
    }
    @Test public void invalidJavaReturnsAnErrorInsteadOfPartiallyRewritingTheDocument() throws Exception {
        try { new Formatter().formatSource("class Demo { int = }"); fail(); }
        catch (FormatterException expected) { assertFalse(expected.diagnostics().isEmpty()); }
    }
}
