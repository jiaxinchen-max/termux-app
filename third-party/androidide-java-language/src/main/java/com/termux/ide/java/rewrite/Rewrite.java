package com.termux.ide.java.rewrite;
import java.nio.file.Path;import java.util.*;import com.itsaky.androidide.lsp.models.TextEdit;import com.itsaky.androidide.lsp.java.compiler.CompilerProvider;
public abstract class Rewrite {public static final Map<Path,TextEdit[]> CANCELLED=Collections.emptyMap();public abstract Map<Path,TextEdit[]> rewrite(CompilerProvider compiler);}
