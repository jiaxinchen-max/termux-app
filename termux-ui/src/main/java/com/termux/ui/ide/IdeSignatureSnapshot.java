package com.termux.ui.ide;

import java.io.*;

/** Exact workspace/caret receipt; the compiler alone identifies invocations and arguments. */
public final class IdeSignatureSnapshot {
    public final IdeDiagnosticsSnapshot sources;
    public final int offset;
    public IdeSignatureSnapshot(File project, File file, IdeEditorSession session, int offset) throws IOException {
        sources = new IdeDiagnosticsSnapshot(project, file, session);
        if (!file.getName().endsWith(".java") || offset < 0 || offset > sources.text.length()
                || offset > 0 && offset < sources.text.length() && Character.isHighSurrogate(sources.text.charAt(offset - 1))
                    && Character.isLowSurrogate(sources.text.charAt(offset))) throw new IOException("Invalid signature position");
        this.offset = offset;
    }
    public boolean matches(File file, IdeEditorSession session, int left, int right) {
        return left == offset && right == offset && sources.matches(file, session);
    }
    public static boolean trigger(CharSequence inserted) {
        return inserted.length() > 0 && inserted.length() <= 2 && (inserted.charAt(0) == '(' || inserted.charAt(0) == ',');
    }
}
