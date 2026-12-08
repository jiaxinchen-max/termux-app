package com.termux.ide.java;

import com.itsaky.androidide.javac.config.JavacConfigProvider;
import com.itsaky.androidide.lsp.java.visitors.FindCompletionsAt;
import com.itsaky.androidide.lsp.java.visitors.FindReferences;
import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import jdkx.lang.model.element.*;
import jdkx.lang.model.type.*;
import jdkx.tools.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;
import openjdk.tools.javac.api.JavacTool;

/** Native-JVM adapter for AndroidIDE's relocated javac and original Java AST visitors.
 * A request owns all compiler state; no AndroidIDE Application, SDK installer, or annotation processor runs.
 */
public final class JavaAnalysis implements AutoCloseable {
    public static final class Input {
        public final File file;
        public final String text;
        public Input(File file, String text) throws IOException { this.file = file.getCanonicalFile(); this.text = text; }
    }
    public static final class Item {
        public final String name, detail, kind;
        public final ImportEdit importEdit;
        transient Element symbol;
        public JavaApiInformation.Api api;
        public String identifierClassMatch;
        Item withSymbol(Element element){this.symbol=element;return this;}
        public Item(String name, String detail, String kind) { this(name, detail, kind, null); }
        Item(String name, String detail, String kind, ImportEdit edit) {
            this.name = name; this.detail = detail; this.kind = kind; this.importEdit = edit;
        }
    }
    public static final class ImportEdit {
        public final int offset;
        public final String name, text;
        public final boolean staticImport;
        ImportEdit(int offset, String name, String text, boolean staticImport) {
            this.offset = offset; this.name = name; this.text = text; this.staticImport = staticImport;
        }
    }
    public static final class Location {
        public final String file;
        public final long start, end;
        public final JavaSourceNavigation.Source source;
        public Location(String file, long start, long end) { this(file, start, end, null); }
        Location(String file, long start, long end, JavaSourceNavigation.Source source) {
            this.file = file; this.start = start; this.end = end; this.source = source;
        }
    }
    public static final class Signature {
        public final String label;
        public final int activeParameter;
        public final boolean active;
        public final List<String> parameters;
        public String documentation;
        public List<String> parameterNames;
        Signature(String label, int activeParameter, boolean active, List<String> parameters) {
            this.label = label; this.activeParameter = activeParameter; this.active = active;
            this.parameters = Collections.unmodifiableList(new ArrayList<>(parameters));
        }
    }
    public static final class Problem {
        public final String file, message, code, severity;
        public final long start, end, line, column;
        private final transient long position;
        private final transient boolean compilerPosition;
        Problem(Diagnostic<? extends JavaFileObject> diagnostic) {
            file = diagnostic.getSource() == null ? "" : diagnostic.getSource().toUri().getPath();
            message = diagnostic.getMessage(Locale.ROOT); code = diagnostic.getCode();
            severity = diagnostic.getKind().name(); start = diagnostic.getStartPosition(); end = diagnostic.getEndPosition();
            line = diagnostic.getLineNumber(); column = diagnostic.getColumnNumber(); position = diagnostic.getPosition(); compilerPosition = true;
        }
        Problem(JavaUnusedThrows.Candidate candidate) {
            file=candidate.root.getSourceFile().toUri().getPath();message=candidate.message();
            code=JavaUnusedThrows.CODE;severity="INFO";start=candidate.start;end=candidate.end;
            position=start;compilerPosition=false;line=candidate.root.getLineMap().getLineNumber(start);column=candidate.root.getLineMap().getColumnNumber(start);
        }
        Problem(String file,com.itsaky.androidide.lsp.models.DiagnosticItem hint,CompilationUnitTree root) {
            this.file=file;message=hint.getMessage();code=hint.getCode();severity=hint.getSeverity().name();start=hint.getRange().getStart().getIndex();end=hint.getRange().getEnd().getIndex();position=start;compilerPosition=false;line=root.getLineMap().getLineNumber(start);column=root.getLineMap().getColumnNumber(start);
        }
        private Problem(Problem old, long start, long end, long position, JavaTriviaEdit edit) {
            file = old.file; message = old.message; code = old.code; severity = old.severity;
            this.start = start; this.end = end; this.position = position; compilerPosition = old.compilerPosition;
            line = position < 0 ? old.line : edit.line(position, compilerPosition);
            column = position < 0 ? old.column : edit.column(position, compilerPosition);
        }
        Problem relocate(JavaTriviaEdit edit) {
            long begin = edit.map(start), finish = edit.map(end), preferred = edit.map(position);
            if (begin == JavaTriviaEdit.AMBIGUOUS || finish == JavaTriviaEdit.AMBIGUOUS || preferred == JavaTriviaEdit.AMBIGUOUS) return null;
            return new Problem(this, begin, finish, preferred, edit);
        }
        boolean inside(int from, int to) {
            return start >= from && end >= start && end <= to && position >= from && position <= to;
        }
        boolean intersects(int from, int to) {
            return start < to && end > from || position >= from && position < to;
        }
        @Override public String toString() { return severity + " " + code + ": " + message; }
    }
    private final StandardJavaFileManager files;
    private final DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
    private final JavacTask task;
    private final Trees trees;
    private final List<CompilationUnitTree> roots = new ArrayList<>();
    private final Map<String, String> content = new HashMap<>();
    private final boolean android;
    private final Collection<File> classpath, bootClasspath;
    private final String sourceVersion;
    private List<JavaUnusedThrows.Candidate> unusedThrows;
    private JavaApiInformation apiInformation;
    private final Map<String,java.util.List<com.itsaky.androidide.lsp.models.DiagnosticItem>> declarationHints=new HashMap<>();
    private JavaImports importInventory;
    private JavaMethodDiagnostics methodDiagnostics;
    private List<Problem> methodProblems;
    private JavaImports importInventory() {
        if(importInventory==null)importInventory=new JavaImports(task,files,trees,roots,android);
        return importInventory;
    }

    public JavaAnalysis(List<Input> inputs, Collection<File> classpath, Collection<File> bootClasspath,
                        String sourceVersion, boolean android) throws Exception {
        this.android = android; this.classpath = new ArrayList<>(classpath);
        this.bootClasspath = new ArrayList<>(bootClasspath); this.sourceVersion = sourceVersion;
        if (inputs.isEmpty() || inputs.size() > 10000) throw new IOException("Invalid Java source count");
        String version = sourceVersion.startsWith("1.") ? sourceVersion.substring(2) : sourceVersion;
        if (version.isEmpty()) version = "8";
        if (!version.matches("[0-9]+") || Integer.parseInt(version) < 8 || Integer.parseInt(version) > 17)
            throw new IOException("Unsupported Java source version: " + sourceVersion);
        // The server processes one request at a time; upstream javac configuration is process-global.
        if (android) JavacConfigProvider.disableModules(); else JavacConfigProvider.enableModules();
        JavacTool compiler = JavacTool.create();
        files = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8);
        try {
            files.setLocation(StandardLocation.CLASS_PATH, existing(classpath));
            if (android) {
                if (bootClasspath.isEmpty()) throw new IOException("Android platform classpath is missing; sync the project");
                files.setLocation(StandardLocation.PLATFORM_CLASS_PATH, existing(bootClasspath));
            }
            ArrayList<JavaFileObject> sources = new ArrayList<>();
            long total = 0;
            for (Input input : inputs) {
                checkCancelled(); total += input.text.length();
                if (total > 32 * 1024 * 1024) throw new IOException("Java sources exceed analysis limit");
                String uri = input.file.toURI().toString(); content.put(uri, input.text);
                sources.add(new SimpleJavaFileObject(input.file.toURI(), JavaFileObject.Kind.SOURCE) {
                    @Override public CharSequence getCharContent(boolean ignoreEncodingErrors) { return input.text; }
                });
            }
            List<String> options = new ArrayList<>(Arrays.asList("-proc:none", "-implicit:none", "-source", version,
                "-target", version, "-Xlint:deprecation", "-Xlint:unchecked", "-Xmaxerrs", "100", "-Xmaxwarns", "100"));
            task = (JavacTask) compiler.getTask(new StringWriter(), files, diagnostics, options, null, sources);
            for (CompilationUnitTree root : task.parse()) roots.add(root);
            checkCancelled(); task.analyze(); checkCancelled(); trees = Trees.instance(task);
        } catch (Exception | Error error) { files.close(); throw error; }
    }
    private static List<File> existing(Collection<File> paths) throws IOException {
        ArrayList<File> result = new ArrayList<>();
        for (File file : paths) if (file.exists()) result.add(file.getCanonicalFile());
        return result;
    }
    public List<Problem> diagnostics() {
        return diagnostics(false);
    }
    public List<Problem> diagnostics(boolean includeUnusedThrows) {
        ArrayList<Problem> result = new ArrayList<>(compilerProblems());
        if(includeUnusedThrows)for(JavaUnusedThrows.Candidate candidate:unusedThrows())result.add(new Problem(candidate));
        return result;
    }
    private List<Problem> compilerProblems() {
        if (methodProblems != null) return methodProblems;
        List<Problem> result = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) result.add(new Problem(diagnostic));
        return result;
    }
    boolean isMethodSnapshot() { return methodProblems != null; }

    boolean canQueryMethod(File file, int offset) {
        return isMethodSnapshot() && !JavaMethodDiagnostics.hasErrors(methodProblems) && methodDiagnostics.canQuery(file, offset);
    }

    JavaMethodDiagnostics.Update updateMethod(File file, String old, String text, boolean diagnosticsOnly) throws Exception {
        CompilationUnitTree root = root(file);
        if (methodDiagnostics == null)
            methodDiagnostics = new JavaMethodDiagnostics((openjdk.tools.javac.api.JavacTaskImpl) task);
        JavaMethodDiagnostics.Update update = methodDiagnostics.update(
            (openjdk.tools.javac.tree.JCTree.JCCompilationUnit) root, file, old, text, compilerProblems(), diagnosticsOnly, diagnostics);
        if (update == null || !update.applied) return update;
        methodProblems = update.problems;
        declarationHints.clear();
        unusedThrows = null;
        content.put(root.getSourceFile().toUri().toString(), text);
        return update;
    }

    private com.itsaky.androidide.lsp.java.compiler.CompileTask declarationTask(CompilationUnitTree root) {
        return new com.itsaky.androidide.lsp.java.compiler.CompileTask((openjdk.tools.javac.api.JavacTaskImpl)task,roots,methodProblems == null ? diagnostics.getDiagnostics() : Collections.emptyList(),root);
    }
    private List<com.itsaky.androidide.lsp.models.DiagnosticItem> declarationHints(CompilationUnitTree root)throws Exception {
        String uri=root.getSourceFile().toUri().toString();
        if(!declarationHints.containsKey(uri)) {
            if(JavaMethodDiagnostics.hasErrors(compilerProblems()))return Collections.emptyList();
            try(AutoCloseable scope=com.itsaky.androidide.projects.FileManager.withContents(content)) {
                List<com.itsaky.androidide.lsp.models.DiagnosticItem> found=new ArrayList<>();
                for(com.itsaky.androidide.lsp.models.DiagnosticItem item:com.itsaky.androidide.lsp.java.providers.DiagnosticsProvider.findDiagnostics(declarationTask(root),java.nio.file.Paths.get(root.getSourceFile().toUri()))) {
                    String code=item.getCode();int start=item.getRange().getStart().getIndex(),end=item.getRange().getEnd().getIndex();
                    if((code.startsWith("ide.java.unused.")&&!code.equals(JavaUnusedThrows.CODE)||code.equals("ide.java.empty.block"))
                        &&start>=0&&end>start&&end<=content.get(uri).length()) {
                        if(found.size()>=100)break;found.add(item);
                    }
                }
                declarationHints.put(uri,Collections.unmodifiableList(found));
            }
        }
        return declarationHints.get(uri);
    }
    public List<Problem> diagnostics(File file,boolean includeUnusedThrows,boolean includeDeclarations)throws Exception {
        List<Problem> result=diagnostics(includeUnusedThrows);
        if(includeDeclarations) {
            CompilationUnitTree root=root(file);
            for(com.itsaky.androidide.lsp.models.DiagnosticItem hint:declarationHints(root))result.add(new Problem(file.getCanonicalPath(),hint,root));
        }
        return result;
    }
    public String fixUnusedDeclaration(File file,long start,long end,String code,String message,String operation)throws Exception {
        CompilationUnitTree root=root(file);String text=content.get(root.getSourceFile().toUri().toString());
        String expected=operation.equals("variable-to-statement")?"ide.java.unused.local":operation.equals("field-to-block")?"ide.java.unused.field":operation.equals("remove-method")?"ide.java.unused.method":operation.equals("remove-class")?"ide.java.unused.class":"";
        if(expected.isEmpty()||!expected.equals(code))throw new IOException("Invalid unused declaration action");
        boolean current=false;
        for(com.itsaky.androidide.lsp.models.DiagnosticItem hint:declarationHints(root))if(hint.getCode().equals(code)&&hint.getMessage().equals(message)
            &&hint.getRange().getStart().getIndex()==start&&hint.getRange().getEnd().getIndex()==end)current=true;
        if(!current||start<0||end<=start||end>text.length())throw new IOException("Unused declaration diagnostic changed");
        com.termux.ide.java.rewrite.Rewrite rewrite;
        if(operation.equals("variable-to-statement"))rewrite=new com.termux.ide.java.rewrite.ConvertVariableToStatement(file.toPath(),(int)start);
        else if(operation.equals("field-to-block"))rewrite=new com.termux.ide.java.rewrite.ConvertFieldToBlock(file.toPath(),(int)start);
        else if(operation.equals("remove-class"))rewrite=new com.termux.ide.java.rewrite.RemoveClass(file.toPath(),(int)start);
        else {
            final TreePath[] selected={null};new TreePathScanner<Void,Void>() {
                @Override public Void visitMethod(MethodTree method,Void unused) {
                    long from=trees.getSourcePositions().getStartPosition(root,method),to=trees.getSourcePositions().getEndPosition(root,method);
                    if(from<=start&&end<=to)selected[0]=getCurrentPath();return super.visitMethod(method,unused);
                }
            }.scan(root,null);
            Element element=selected[0]==null?null:trees.getElement(selected[0]);
            if(!(element instanceof ExecutableElement)||element.getKind()!=ElementKind.METHOD)throw new IOException("No removable source method");
            ExecutableElement method=(ExecutableElement)element;String owner=((TypeElement)method.getEnclosingElement()).getQualifiedName().toString();
            String[] parameters=method.getParameters().stream().map(p->task.getTypes().erasure(p.asType()).toString()).toArray(String[]::new);
            rewrite=new com.termux.ide.java.rewrite.RemoveMethod(owner,method.getSimpleName().toString(),parameters);
        }
        com.itsaky.androidide.lsp.java.compiler.CompilerProvider provider=new com.itsaky.androidide.lsp.java.compiler.CompilerProvider() {
            private void same(java.nio.file.Path path){if(!file.toPath().toAbsolutePath().normalize().equals(path.toAbsolutePath().normalize()))throw new IllegalArgumentException("Rewrite left selected source");}
            public com.itsaky.androidide.lsp.java.parser.ParseTask parse(java.nio.file.Path path){same(path);return new com.itsaky.androidide.lsp.java.parser.ParseTask(task,root);}
            public com.itsaky.androidide.lsp.java.compiler.SynchronizedTask compile(java.nio.file.Path path){same(path);return new com.itsaky.androidide.lsp.java.compiler.SynchronizedTask(declarationTask(root));}
            public java.nio.file.Path findTypeDeclaration(String name){TypeElement type=task.getElements().getTypeElement(name);TreePath path=type==null?null:trees.getPath(type);return path!=null&&path.getCompilationUnit()==root?file.toPath():NOT_FOUND;}
        };
        Map<java.nio.file.Path,com.itsaky.androidide.lsp.models.TextEdit[]> changes=rewrite.rewrite(provider);
        if(changes==null||changes.size()!=1||!changes.containsKey(file.toPath()))throw new IOException("Original rewrite is unavailable here");
        com.itsaky.androidide.lsp.models.TextEdit[] edits=changes.get(file.toPath());
        if(edits==null||edits.length<1||edits.length>2)throw new IOException("Invalid original rewrite edits");
        String formatted=applyOriginalEdits(root,text,edits);
        verifyGeneratedEdit(file,formatted,"unused declaration");return formatted;
    }
    private static String applyOriginalEdits(CompilationUnitTree root,String text,com.itsaky.androidide.lsp.models.TextEdit[] edits)throws Exception {
        List<int[]> ranges=new ArrayList<>();
        for(com.itsaky.androidide.lsp.models.TextEdit edit:edits) {
            com.itsaky.androidide.models.Position left=edit.getRange().getStart(),right=edit.getRange().getEnd();
            long from=originalRangeOffset(root,text,left),to=originalRangeOffset(root,text,right);
            if(from<0||to<from||to>text.length())throw new IOException("Invalid original rewrite range");ranges.add(new int[]{(int)from,(int)to});
        }
        StringBuilder after=new StringBuilder(text);int boundary=text.length();
        for(int i=edits.length-1;i>=0;i--){int[] range=ranges.get(i);if(range[1]>boundary)throw new IOException("Overlapping original rewrite");after.replace(range[0],range[1],edits[i].getNewText());boundary=range[0];}
        if(after.toString().equals(text))throw new IOException("Original rewrite did not change the source");
        return after.toString();
    }
    // Original Range columns expand tabs; javac's getPosition inverse is not exact for tabs.
    // Invert the same native getColumnNumber monotonically, without changing original rewrites.
    private static int originalRangeOffset(CompilationUnitTree root,String text,com.itsaky.androidide.models.Position position)throws IOException {
        if(position.getLine()<0||position.getColumn()<0)throw new IOException("Invalid original rewrite position");
        LineMap map=root.getLineMap();int low;
        try{low=(int)map.getStartPosition(position.getLine()+1);}catch(IndexOutOfBoundsException error){throw new IOException("Original rewrite line is outside source",error);}
        if(low<0||low>text.length())throw new IOException("Original rewrite line is outside source");
        int high=low;while(high<text.length()&&text.charAt(high)!='\r'&&text.charAt(high)!='\n')high++;
        long wanted=(long)position.getColumn()+1;
        while(low<high){checkCancelled();int middle=low+(high-low)/2;if(map.getColumnNumber(middle)<wanted)low=middle+1;else high=middle;}
        if(map.getColumnNumber(low)!=wanted)throw new IOException("Original rewrite column is outside source");
        return low;
    }
    public static final class CreatedMethod {
        public final String targetFile,targetBefore,formatted;
        CreatedMethod(File target,String before,String after)throws IOException {targetFile=target.getCanonicalPath();targetBefore=before;formatted=after;}
    }
    public CreatedMethod createMissingMethod(File file,long start,long end,String code,String message,int tabWidth,boolean softTabs)throws Exception {
        CompilationUnitTree caller=root(file);String text=content.get(caller.getSourceFile().toUri().toString());
        if(!"compiler.err.cant.resolve.location.args".equals(code)||start<0||end<=start||end>text.length())throw new IOException("Invalid missing method diagnostic");
        boolean current=false;
        for(Diagnostic<? extends JavaFileObject> problem:diagnostics.getDiagnostics())if(problem.getKind()==Diagnostic.Kind.ERROR&&code.equals(problem.getCode())
            &&problem.getSource()!=null&&problem.getSource().toUri().equals(caller.getSourceFile().toUri())&&problem.getStartPosition()==start&&problem.getEndPosition()==end&&problem.getMessage(Locale.ROOT).equals(message))current=true;
        if(!current)throw new IOException("Missing method diagnostic changed");
        if(tabWidth!=2&&tabWidth!=4&&tabWidth!=6&&tabWidth!=8)throw new IOException("Invalid indentation width");
        com.itsaky.androidide.lsp.java.compiler.CompilerProvider provider=new com.itsaky.androidide.lsp.java.compiler.CompilerProvider() {
            private void same(java.nio.file.Path path){if(!file.toPath().toAbsolutePath().normalize().equals(path.toAbsolutePath().normalize()))throw new IllegalArgumentException("Compilation left selected source");}
            public com.itsaky.androidide.lsp.java.parser.ParseTask parse(java.nio.file.Path path){same(path);return new com.itsaky.androidide.lsp.java.parser.ParseTask(task,caller);}
            public com.itsaky.androidide.lsp.java.compiler.SynchronizedTask compile(java.nio.file.Path path){same(path);return new com.itsaky.androidide.lsp.java.compiler.SynchronizedTask(declarationTask(caller));}
            public java.nio.file.Path findTypeDeclaration(String name){TypeElement type=task.getElements().getTypeElement(name);TreePath path=type==null?null:trees.getPath(type);return path==null?NOT_FOUND:java.nio.file.Paths.get(path.getCompilationUnit().getSourceFile().toUri());}
        };
        Map<java.nio.file.Path,com.itsaky.androidide.lsp.models.TextEdit[]> changes;
        try(AutoCloseable scope=MissingMethodSettings.with(tabWidth,softTabs)) {changes=new com.termux.ide.java.rewrite.CreateMissingMethod(file.toPath(),(int)start).rewrite(provider);}
        if(changes==null||changes.size()!=1)throw new IOException("Original missing method rewrite is unavailable here");
        java.nio.file.Path targetPath=changes.keySet().iterator().next();File target=targetPath.toFile().getCanonicalFile();CompilationUnitTree targetRoot=root(target);String before=content.get(targetRoot.getSourceFile().toUri().toString());
        if(before==null||before.length()>128*1024)throw new IOException("Method target exceeds editor limit");
        com.itsaky.androidide.lsp.models.TextEdit[] edits=changes.get(targetPath);
        if(edits==null||edits.length!=1)throw new IOException("Invalid original method edits");
        // Original generator uses LF; transport to the target document's existing newline style.
        String newline=before.contains("\r\n")?"\r\n":"\n";
        edits[0].setNewText(edits[0].getNewText().replace("\r\n","\n").replace("\n",newline));
        String formatted=applyOriginalEdits(targetRoot,before,edits);
        if(formatted.length()>128*1024||formatted.equals(before))throw new IOException("Invalid generated method size");
        verifyGeneratedEdit(target,formatted,"missing method",file.getCanonicalPath()+"\n"+code+"\n"+message);
        return new CreatedMethod(target,before,formatted);
    }
    private List<JavaUnusedThrows.Candidate> unusedThrows() {
        if(unusedThrows==null) {
            boolean errors=JavaMethodDiagnostics.hasErrors(compilerProblems());
            unusedThrows=errors?Collections.emptyList():JavaUnusedThrows.find(task,trees,roots);
        }
        return unusedThrows;
    }
    public JavaSelection.Range expandSelection(File file,int start,int end)throws Exception {
        CompilationUnitTree root=root(file);
        return JavaSelection.expand(trees,root,content.get(root.getSourceFile().toUri().toString()),start,end);
    }
    /** Explicit diagnostic action: exact type inventory lookup, never a one-letter prefix scan. */
    public List<Item> addImport(File file, long from, long to, String code) throws Exception {
        return addImport(file, from, to, code, false);
    }
    List<Item> addImport(File file, long from, long to, String code, boolean staticImport) throws Exception {
        CompilationUnitTree root = root(file);
        String text = content.get(root.getSourceFile().toUri().toString());
        boolean method = staticImport && "compiler.err.cant.resolve.location.args".equals(code);
        if (!("compiler.err.cant.resolve.location".equals(code) || method) || from < 0 || to <= from || to > text.length())
            throw new IOException("Invalid import diagnostic");
        Diagnostic<? extends JavaFileObject> current = null;
        for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
            checkCancelled();
            if (diagnostic.getKind() == Diagnostic.Kind.ERROR && code.equals(diagnostic.getCode())
                    && diagnostic.getSource() != null && diagnostic.getSource().toUri().equals(root.getSourceFile().toUri())
                    && diagnostic.getStartPosition() == from && diagnostic.getEndPosition() == to) current = diagnostic;
        }
        if (current == null) throw new IOException("Import diagnostic changed");
        int start = (int)from, end = (int)to;
        String name = text.substring(start, end);
        if (!Character.isJavaIdentifierStart(name.codePointAt(0))) throw new IOException("Invalid import identifier");
        for (int i = 0; i < name.length();) {
            int cp = name.codePointAt(i);
            if (!Character.isJavaIdentifierPart(cp)) throw new IOException("Invalid import identifier");
            i += Character.charCount(cp);
        }
        final TreePath[] target = {null};
        new TreePathScanner<Void, Void>() {
            @Override public Void visitIdentifier(IdentifierTree tree, Void ignored) {
                if (trees.getSourcePositions().getStartPosition(root, tree) == start
                        && trees.getSourcePositions().getEndPosition(root, tree) == end
                        && tree.getName().contentEquals(name)) target[0] = getCurrentPath();
                return super.visitIdentifier(tree, ignored);
            }
        }.scan(root, null);
        if (target[0] == null) {
            if (staticImport) return Collections.emptyList();
            throw new IOException("Import identifier changed");
        }
        if (staticImport) {
            Tree parent = target[0].getParentPath().getLeaf();
            boolean unqualifiedCall = parent instanceof MethodInvocationTree
                && ((MethodInvocationTree)parent).getMethodSelect() == target[0].getLeaf();
            if (method != unqualifiedCall || parent instanceof ImportTree) return Collections.emptyList();
            List<Item> choices = new ArrayList<>();
            String problem = file.getCanonicalPath() + "\n" + code + "\n" + current.getMessage(Locale.ROOT);
            Map<Long, String> bindings = staticImportBindings(root, name);
            for (Item item : importInventory().staticImports(root, trees.getScope(target[0]), text, start, name, method)) {
                checkCancelled();
                ImportEdit edit = item.importEdit;
                try {
                    verifyGeneratedEdit(file, text.substring(0, edit.offset) + edit.text + text.substring(edit.offset),
                        "static import", problem, false, verified -> {
                            Map<Long, String> after = verified.staticImportBindings(verified.root(file), name);
                            String binding = after.get(from + edit.text.length());
                            String owner = edit.name.substring(0, edit.name.length() - name.length() - 1);
                            String expected = owner + (method ? "#" + name + "(" : "#" + item.kind + ":" + name);
                            if (binding == null || (method ? !binding.startsWith(expected) : !binding.equals(expected)))
                                throw new EditVerificationException("Static import did not bind the selected member");
                            for (Map.Entry<Long, String> prior : bindings.entrySet()) {
                                long position = prior.getKey();
                                if (position >= edit.offset) position += edit.text.length();
                                if (!prior.getValue().equals(after.get(position)))
                                    throw new EditVerificationException("Static import would change an existing binding");
                            }
                        });
                    choices.add(item);
                } catch (EditVerificationException rejected) {
                    // Inapplicable overloads, inaccessible imports or conflicts can fail attribution.
                }
                if (choices.size() >= 12) break;
            }
            return choices;
        }
        TreeMap<String, Item> items = new TreeMap<>();
        importInventory().addTypes(root, trees.getScope(target[0]), text, start, name, items, true);
        items.values().removeIf(item -> item.importEdit == null);
        return new ArrayList<>(items.values());
    }
    private Map<Long, String> staticImportBindings(CompilationUnitTree root, String name) {
        Map<Long, String> result = new HashMap<>();
        new TreePathScanner<Void, Void>() {
            @Override public Void visitIdentifier(IdentifierTree tree, Void ignored) {
                if (tree.getName().contentEquals(name)) {
                    Element element = trees.getElement(getCurrentPath());
                    if (element != null && (element.getKind() == ElementKind.METHOD
                            || element.getKind() == ElementKind.FIELD || element.getKind() == ElementKind.ENUM_CONSTANT)) {
                        String key = JavaSourceNavigation.key(element, task);
                        if (key != null) result.put(trees.getSourcePositions().getStartPosition(root, tree), key);
                    }
                }
                return super.visitIdentifier(tree, ignored);
            }
        }.scan(root, null);
        return result;
    }
    /** Batch orchestration of the existing exact diagnostic import engine. */
    public static final class ImportGroup {
        public final String name;
        public final List<String> choices;
        ImportGroup(String name,List<String> choices){this.name=name;this.choices=Collections.unmodifiableList(choices);}
    }
    private Map<String,List<Item>> autoImportItems(File file)throws Exception {
        CompilationUnitTree root=root(file);String text=content.get(root.getSourceFile().toUri().toString());
        Map<String,List<Item>> groups=new LinkedHashMap<>();Set<String> seen=new HashSet<>();
        for(Diagnostic<? extends JavaFileObject> problem:diagnostics.getDiagnostics()) {
            checkCancelled();long start=problem.getStartPosition(),end=problem.getEndPosition();
            if(problem.getKind()!=Diagnostic.Kind.ERROR||!"compiler.err.cant.resolve.location".equals(problem.getCode())
                ||problem.getSource()==null||!problem.getSource().toUri().equals(root.getSourceFile().toUri())
                ||start<0||end<=start||end>text.length())continue;
            String name=text.substring((int)start,(int)end);
            if(!seen.add(name))continue;
            List<Item> choices=addImport(file,start,end,problem.getCode());
            if(!choices.isEmpty()) {
                if(groups.size()>=128)throw new IOException("Too many unresolved import names");
                groups.put(name,choices);
            }
        }
        return groups;
    }
    public List<ImportGroup> autoImports(File file)throws Exception {
        List<ImportGroup> result=new ArrayList<>();
        for(Map.Entry<String,List<Item>> entry:autoImportItems(file).entrySet()) {
            List<String> choices=new ArrayList<>();for(Item item:entry.getValue())choices.add(item.importEdit.name);
            result.add(new ImportGroup(entry.getKey(),choices));
        }
        return result;
    }
    public String applyAutoImports(File file,Map<String,String> selected)throws Exception {
        Map<String,List<Item>> groups=autoImportItems(file);
        if(selected==null||selected.size()>128||!groups.keySet().equals(selected.keySet()))throw new IOException("Import choices changed");
        CompilationUnitTree root=root(file);String text=content.get(root.getSourceFile().toUri().toString());
        if(groups.isEmpty())return text;
        ImportEdit first=null;List<String> declarations=new ArrayList<>();String newline=text.contains("\r\n")?"\r\n":"\n";
        for(Map.Entry<String,List<Item>> group:groups.entrySet()) {
            checkCancelled();ImportEdit edit=null;
            for(Item item:group.getValue())if(item.importEdit.name.equals(selected.get(group.getKey())))edit=item.importEdit;
            if(edit==null)throw new IOException("Selected import is unavailable: "+group.getKey());
            if(first==null)first=edit;
            if(first.offset!=edit.offset)throw new IOException("Import header changed");
            declarations.add("import "+edit.name+";");
        }
        String needle="import "+first.name+";";int position=first.text.indexOf(needle);
        if(position<0||position!=first.text.lastIndexOf(needle))throw new IOException("Invalid import header");
        String header=first.text.substring(0,position)+String.join(newline,declarations)+first.text.substring(position+needle.length());
        String formatted=text.substring(0,first.offset)+header+text.substring(first.offset);
        verifyGeneratedEdit(file,formatted,"batch imports");
        return formatted;
    }
    public List<Item> complete(File file, int offset) throws Exception {
        return complete(file, offset, null);
    }

    List<Item> complete(File file, int offset, Boolean matchLowercaseClasses) throws Exception {
        return complete(file, offset, matchLowercaseClasses, false, null);
    }

    List<Item> complete(File file, int offset, Boolean matchLowercaseClasses,
            boolean staticCompletions, JavaStaticMemberIndex index) throws Exception {
        CompilationUnitTree root = root(file); String text = content.get(root.getSourceFile().toUri().toString());
        if (offset < 0 || offset > text.length()) throw new IOException("Invalid completion position");
        JavaImports imports = importInventory();
        List<Item> imported = imports.completeImport(root, text, offset);
        if (imported != null) return withApiInformation(imported);
        TreePath path = new FindCompletionsAt(task) {
            @Override public TreePath visitCase(CaseTree tree, Long position) {
                // Upstream's scanner dereferences getExpression() for a default label.
                if (tree.getExpression() != null) return super.visitCase(tree, position);
                return reduce(scan(tree.getStatements(), position), scan(tree.getBody(), position));
            }
        }.scan(root, (long) offset);
        if (path == null || path.getLeaf() instanceof ImportTree) return Collections.emptyList();
        int prefixStart = offset;
        while (prefixStart > 0 && Character.isJavaIdentifierPart(text.codePointBefore(prefixStart)))
            prefixStart -= Character.charCount(text.codePointBefore(prefixStart));
        String prefix = text.substring(prefixStart, offset);
        TreeMap<String, Item> items = new TreeMap<>();
        Scope scope = trees.getScope(path);
        if (path.getLeaf() instanceof MemberSelectTree) {
            MemberSelectTree select = (MemberSelectTree) path.getLeaf();
            addMembers(new TreePath(path, select.getExpression()), scope, prefix, items);
        } else if (path.getLeaf() instanceof MemberReferenceTree) {
            MemberReferenceTree reference = (MemberReferenceTree) path.getLeaf();
            TypeMirror type=trees.getTypeMirror(new TreePath(path,reference.getQualifierExpression()));
            while(type instanceof TypeVariable)type=((TypeVariable)type).getUpperBound();
            JavaMemberReferences transport=new JavaMemberReferences(task,type instanceof DeclaredType?(DeclaredType)type:null);
            com.itsaky.androidide.lsp.java.providers.completion.MemberReferenceCompletionProvider provider=new com.itsaky.androidide.lsp.java.providers.completion.MemberReferenceCompletionProvider(
                file.toPath(),offset,new com.itsaky.androidide.lsp.java.compiler.JavaCompilerService(transport),new com.itsaky.androidide.lsp.api.IServerSettings(){});
            List<Item> references=new ArrayList<>(provider.doComplete(declarationTask(root),path,prefix,false).getItems());
            references.removeIf(item->!item.name.startsWith(prefix));
            if(references.size()>1000)throw new IOException("Java completion item limit reached");
            return withApiInformation(references);
        } else {
            boolean staticContext = false;
            for (TreePath parent = path; parent != null; parent = parent.getParentPath()) {
                if (parent.getLeaf() instanceof MethodTree) {
                    staticContext = ((MethodTree) parent.getLeaf()).getModifiers().getFlags().contains(Modifier.STATIC); break;
                }
                if (parent.getLeaf() instanceof BlockTree && ((BlockTree) parent.getLeaf()).isStatic()) { staticContext = true; break; }
                if (parent.getLeaf() instanceof ClassTree) break;
            }
            for (Scope current = scope; current != null; current = current.getEnclosingScope()) {
                checkCancelled();
                for (Element element : current.getLocalElements()) if (allowedInScope(element, staticContext)) add(element, prefix, items);
            }
            if (scope.getEnclosingClass() != null)
                for (Element member : task.getElements().getAllMembers(scope.getEnclosingClass()))
                    if (allowedInScope(member, staticContext)) add(member, prefix, items);
        }
        if (path.getLeaf() instanceof IdentifierTree) {
            if (matchLowercaseClasses == null) {
                if (prefix.codePointCount(0, prefix.length()) >= 2)
                    imports.addTypes(root, scope, text, prefixStart, prefix, items);
            } else if (items.size() < JavaImports.MAX_IDENTIFIER_ITEMS && prefix.length() <= 128
                    && (matchLowercaseClasses || !prefix.isEmpty() && Character.isUpperCase(prefix.codePointAt(0)))) {
                imports.addIdentifierTypes(root, scope, text, prefixStart, prefix, items);
            }
        }
        if (staticCompletions && path.getLeaf() instanceof IdentifierTree
                && trees.getSourcePositions().getStartPosition(root, path.getLeaf()) == prefixStart
                && staticExpression(path)) {
            Tree parent = path.getParentPath().getLeaf();
            boolean methodOnly = parent instanceof MethodInvocationTree && ((MethodInvocationTree)parent).getMethodSelect() == path.getLeaf();
            imports.addStaticCompletions(root, scope, text, prefixStart, prefix, methodOnly, index, items);
        }
        if (items.size() > 1000) throw new IOException("Java completion item limit reached");
        List<Item> candidates = new ArrayList<>(items.values());
        if (matchLowercaseClasses != null && path.getLeaf() instanceof IdentifierTree)
            candidates.sort(Comparator.comparing(item -> item.identifierClassMatch == null
                ? item.name.equals(prefix) ? MatchLevel.CASE_SENSITIVE_EQUAL : MatchLevel.CASE_SENSITIVE_PREFIX
                : MatchLevel.valueOf(item.identifierClassMatch)));
        return withApiInformation(candidates);
    }
    private static boolean staticExpression(TreePath path) {
        Tree leaf = path.getLeaf(), parent = path.getParentPath().getLeaf();
        if (parent instanceof VariableTree) return ((VariableTree)parent).getInitializer() == leaf;
        if (parent instanceof AssignmentTree) return ((AssignmentTree)parent).getExpression() == leaf;
        if (parent instanceof CompoundAssignmentTree) return ((CompoundAssignmentTree)parent).getExpression() == leaf;
        if (parent instanceof TypeCastTree) return ((TypeCastTree)parent).getExpression() == leaf;
        if (parent instanceof InstanceOfTree) return ((InstanceOfTree)parent).getExpression() == leaf;
        if (parent instanceof NewClassTree) return ((NewClassTree)parent).getArguments().contains(leaf);
        if (parent instanceof NewArrayTree) {
            NewArrayTree array = (NewArrayTree)parent;
            return array.getDimensions().contains(leaf) || array.getInitializers() != null && array.getInitializers().contains(leaf);
        }
        if (parent instanceof ErroneousTree)
            return path.getParentPath().getParentPath().getLeaf() instanceof ExpressionStatementTree;
        return parent instanceof MethodInvocationTree || parent instanceof ReturnTree || parent instanceof ThrowTree
            || parent instanceof YieldTree || parent instanceof BinaryTree || parent instanceof UnaryTree
            || parent instanceof ParenthesizedTree || parent instanceof ConditionalExpressionTree
            || parent instanceof ExpressionStatementTree || parent instanceof ArrayAccessTree
            || parent instanceof LambdaExpressionTree;
    }

    private List<Item> withApiInformation(List<Item> items)throws IOException {
        if(!android)return items;
        if(apiInformation==null)apiInformation=new JavaApiInformation(task,trees,bootClasspath);
        for(Item item:items){checkCancelled();item.api=apiInformation.info(item.symbol,item.kind);}
        return items;
    }
    private void addMembers(TreePath expression, Scope scope, String prefix, Map<String, Item> result) throws Exception {
        TypeMirror type = trees.getTypeMirror(expression);
        if (type == null || type.getKind() == TypeKind.ERROR) return;
        Element target = trees.getElement(expression);
        boolean staticOnly = target instanceof TypeElement;
        if (type.getKind() == TypeKind.ARRAY) {
            if ("length".startsWith(prefix)) result.put("length", new Item("length", "int", "FIELD"));
            if ("clone".startsWith(prefix)) result.put("clone", new Item("clone", "()" + type, "METHOD"));
            type = task.getElements().getTypeElement("java.lang.Object").asType();
        }
        while (type instanceof TypeVariable) type = ((TypeVariable) type).getUpperBound();
        if (type instanceof IntersectionType) {
            for (TypeMirror bound : ((IntersectionType) type).getBounds()) addDeclaredMembers(bound, scope, prefix, result, staticOnly);
            return;
        }
        addDeclaredMembers(type, scope, prefix, result, staticOnly);
    }
    private void addDeclaredMembers(TypeMirror type, Scope scope, String prefix, Map<String, Item> result, boolean staticOnly) throws Exception {
        if (!(type instanceof DeclaredType)) return;
        DeclaredType declared = (DeclaredType) type;
        for (Element member : task.getElements().getAllMembers((TypeElement) declared.asElement())) {
            checkCancelled();
            if (staticOnly && !member.getModifiers().contains(Modifier.STATIC)) continue;
            if (member.getKind() == ElementKind.CONSTRUCTOR || !trees.isAccessible(scope, member, declared)) continue;
            String name = member.getSimpleName().toString();
            if (!name.startsWith(prefix) || name.startsWith("<") || name.isEmpty()) continue;
            String detail = task.getTypes().asMemberOf(declared, member).toString();
            result.putIfAbsent(name + ":" + detail, new Item(name, detail, member.getKind().name()).withSymbol(member));
        }
    }
    private boolean allowedInScope(Element element, boolean staticContext) {
        if (!staticContext) return true;
        if (element.getSimpleName().contentEquals("this") || element.getSimpleName().contentEquals("super")) return false;
        return !(element.getEnclosingElement() instanceof TypeElement)
            || element instanceof TypeElement || element.getModifiers().contains(Modifier.STATIC);
    }
    private void add(Element element, String prefix, Map<String, Item> items) {
        if (element instanceof TypeElement && element.asType().getKind() == TypeKind.ERROR) return;
        String name = element.getSimpleName().toString();
        if (!name.startsWith(prefix) || name.startsWith("<") || name.isEmpty()) return;
        String detail = element.asType().toString();
        items.putIfAbsent(name + ":" + detail, new Item(name, detail, element.getKind().name()).withSymbol(element));
    }
    public List<Location> definition(File file, int offset) throws Exception {
        return definition(file, offset, Collections.emptyList());
    }
    List<Location> definition(File file, int offset, List<JavaSourceNavigation.Attachment> attachments) throws Exception {
        Element element = elementAt(root(file), offset);
        if (element == null) return Collections.emptyList();
        TreePath declaration = trees.getPath(element);
        if (declaration != null) {
            Location local = declarationLocation(element, declaration);
            if (local.start >= 0 && local.end > local.start) return Collections.singletonList(local);
        }
        Location external = JavaSourceNavigation.find(element, task, attachments, classpath, bootClasspath, sourceVersion, android);
        return external == null ? Collections.emptyList() : Collections.singletonList(external);
    }
    Location declaration(String key) throws InterruptedIOException {
        List<Location> found = new ArrayList<>();
        for (CompilationUnitTree root : roots) {
            checkCancelled();
            new TreePathScanner<Void, Void>() {
                private void accept() {
                    Element element = trees.getElement(getCurrentPath());
                    if (element == null || !key.equals(JavaSourceNavigation.key(element, task))) return;
                    TreePath declaration = getCurrentPath();
                    Location location = declarationLocation(element, declaration);
                    if (location.start >= 0 && location.end > location.start) found.add(location);
                }
                @Override public Void visitClass(ClassTree node, Void unused) { accept(); return super.visitClass(node, unused); }
                @Override public Void visitMethod(MethodTree node, Void unused) { accept(); return super.visitMethod(node, unused); }
                @Override public Void visitVariable(VariableTree node, Void unused) { accept(); return super.visitVariable(node, unused); }
            }.scan(root, null);
        }
        return found.size() == 1 ? found.get(0) : null;
    }
    public List<Location> references(File file, int offset) throws Exception {
        Element element = elementAt(root(file), offset);
        if (element == null) return Collections.emptyList();
        ArrayList<TreePath> matches = new ArrayList<>();
        for (CompilationUnitTree root : roots) { checkCancelled(); new FindReferences(task, element).scan(root, matches); }
        ArrayList<Location> result = new ArrayList<>();
        for (TreePath match : matches) result.add(location(match));
        return result;
    }
    JavaImplementMethods.Result implementMethods(File file, int offset, String indent) throws Exception {
        CompilationUnitTree root=root(file);
        return JavaImplementMethods.generate(task,trees,root,content.get(root.getSourceFile().toUri().toString()),offset,indent);
    }
    JavaAccessors.Result accessors(File file,int offset,String indent,Set<String> fields)throws Exception {
        CompilationUnitTree root=root(file);
        return JavaAccessors.generate(task,trees,root,content.get(root.getSourceFile().toUri().toString()),offset,indent,fields);
    }
    JavaConstructor.Result constructor(File file,int offset,String indent,Set<String> fields)throws Exception {
        CompilationUnitTree root=root(file);
        JavaConstructor.Result result=JavaConstructor.generate(task,trees,root,content.get(root.getSourceFile().toUri().toString()),offset,indent,fields);
        if(fields!=null)verifyGeneratedEdit(file,result.formatted,"constructor");
        return result;
    }
    JavaToString.Result toStringMethod(File file,int offset,String indent,Set<String> fields)throws Exception {
        CompilationUnitTree root=root(file);
        JavaToString.Result result=JavaToString.generate(task,trees,root,content.get(root.getSourceFile().toUri().toString()),offset,indent,fields);
        if(fields!=null)verifyGeneratedEdit(file,result.formatted,"toString");
        return result;
    }
    String addThrows(File file,long start,long end,String code,String message)throws Exception {
        checkCancelled(); CompilationUnitTree root=root(file);
        String formatted=JavaThrows.generate(task,trees,root,content.get(root.getSourceFile().toUri().toString()),
            diagnostics.getDiagnostics(),start,end,code,message);
        verifyGeneratedEdit(file,formatted,"throws declaration",file.getCanonicalPath()+"\n"+code+"\n"+message);
        return formatted;
    }
    String suppressUnchecked(File file,long start,long end,String code,String message)throws Exception {
        checkCancelled(); CompilationUnitTree root=root(file);
        String formatted=JavaSuppressUnchecked.generate(trees,root,content.get(root.getSourceFile().toUri().toString()),
            diagnostics.getDiagnostics(),start,end,code,message);
        verifyGeneratedEdit(file,formatted,"unchecked suppression",file.getCanonicalPath()+"\n"+code+"\n"+message);
        return formatted;
    }
    String removeUnusedThrows(File file,long start,long end,String code,String message)throws Exception {
        checkCancelled();CompilationUnitTree root=root(file);
        if(!JavaUnusedThrows.CODE.equals(code))throw new IOException("Unsupported unused throws diagnostic");
        JavaUnusedThrows.Candidate selected=null;
        for(JavaUnusedThrows.Candidate candidate:unusedThrows())if(candidate.root==root&&candidate.start==start&&candidate.end==end&&candidate.message().equals(message)){selected=candidate;break;}
        if(selected==null)throw new IOException("Unused throws diagnostic changed; check the current draft again");
        String text=content.get(root.getSourceFile().toUri().toString());
        String after=JavaUnusedThrows.remove(task,trees,selected,text);
        verifyGeneratedEdit(file,after,"unused throws removal",file.getCanonicalPath()+"\n"+code+"\n"+message,true);
        return after;
    }
    private static final class EditVerificationException extends IOException {
        EditVerificationException(String message) { super(message); }
    }
    private void verifyGeneratedEdit(File file,String formatted,String kind)throws Exception {
        verifyGeneratedEdit(file,formatted,kind,null);
    }
    private void verifyGeneratedEdit(File file,String formatted,String kind,String removedProblem)throws Exception {
        verifyGeneratedEdit(file,formatted,kind,removedProblem,false);
    }
    private void verifyGeneratedEdit(File file,String formatted,String kind,String removedProblem,boolean includeUnusedThrows)throws Exception {
        verifyGeneratedEdit(file, formatted, kind, removedProblem, includeUnusedThrows, null);
    }
    private interface VerifiedEdit {
        void check(JavaAnalysis verified) throws Exception;
    }
    private void verifyGeneratedEdit(File file,String formatted,String kind,String removedProblem,boolean includeUnusedThrows,
            VerifiedEdit check)throws Exception {
            Map<String,Integer> existing=new HashMap<>();
            int before=0;
            for(Problem problem:diagnostics(includeUnusedThrows)) {
                String key=problem.file+"\n"+problem.code+"\n"+problem.message;
                if(problem.severity.equals("ERROR"))existing.merge(key,1,Integer::sum);
                if(key.equals(removedProblem))before++;
            }
            List<Input> inputs=new ArrayList<>();for(Map.Entry<String,String> source:content.entrySet()) {
                File path=new File(URI.create(source.getKey()));inputs.add(new Input(path,path.equals(file.getCanonicalFile())?formatted:source.getValue()));
            }
            try(JavaAnalysis verified=new JavaAnalysis(inputs,classpath,bootClasspath,sourceVersion,android)) {
                int after=0;
                for(Problem problem:verified.diagnostics(includeUnusedThrows)) {
                    String key=problem.file+"\n"+problem.code+"\n"+problem.message;int count=existing.getOrDefault(key,0);
                    if(key.equals(removedProblem))after++;
                    if(problem.severity.equals("ERROR")) {
                        if(count==0)throw new EditVerificationException("Generated "+kind+" would introduce a Java error: "+problem.message);
                        existing.put(key,count-1);
                    }
                }
                if(removedProblem!=null&&after>=before)
                    throw new EditVerificationException("The edit did not resolve the selected diagnostic");
                if (check != null) check.check(verified);
            }
    }
    JavaOverrideMethods.Result overrideMethods(File file,int offset,String indent,Set<String> methods)throws Exception {
        CompilationUnitTree root=root(file);
        JavaOverrideMethods.Result result=JavaOverrideMethods.generate(task,trees,root,content.get(root.getSourceFile().toUri().toString()),offset,indent,methods);
        if(methods!=null)verifyGeneratedEdit(file,result.formatted,"overrides");
        return result;
    }
    public List<Signature> signatures(File file, int offset) throws Exception {
        return signatures(file,offset,Collections.emptyList());
    }
    List<Signature> signatures(File file,int offset,List<JavaSourceNavigation.Attachment> attachments)throws Exception {
        CompilationUnitTree root=root(file);
        Map<String,Map<String,JavaSignatureDocs.Info>> attached=new HashMap<>();
        Map<ExecutableElement,JavaSignatureDocs.Info> local=new HashMap<>();
        return new JavaSignatures(task,trees,root,content.get(root.getSourceFile().toUri().toString()),offset,
            diagnostics.getDiagnostics(),method->{
                if(local.containsKey(method))return local.get(method);
                JavaSignatureDocs.Info info;
                TreePath declaration=trees.getPath(method);
                if(declaration!=null)info=JavaSignatureDocs.read(task,declaration);
                else try{info=JavaSourceNavigation.signatureInfo(method,task,attachments,classpath,bootClasspath,sourceVersion,android,attached);}
                catch(InterruptedIOException cancelled){throw cancelled;}
                catch(java.util.concurrent.CancellationException cancelled){throw cancelled;}
                catch(Exception unavailable){info=null;}
                local.put(method,info);return info;
            }).compute();
    }
    Map<String,JavaSignatureDocs.Info> sourceSignatureInfos()throws IOException {
        Map<String,JavaSignatureDocs.Info> result=new HashMap<>();Set<String> ambiguous=new HashSet<>();
        int[] methods={0},docChars={0};IOException[] failure={null};
        for(CompilationUnitTree root:roots){
            checkCancelled();
            new TreePathScanner<Void,Void>(){
                @Override public Void scan(Tree tree,Void ignored){if(failure[0]!=null||methods[0]>1024)return null;return super.scan(tree,ignored);}
                @Override public Void visitMethod(MethodTree method,Void ignored){
                    try{
                        checkCancelled();if(++methods[0]>1024)return null;
                        if(trees.getSourcePositions().getStartPosition(root,method)<0||trees.getSourcePositions().getEndPosition(root,method)<0)return null;
                        Element element=trees.getElement(getCurrentPath());String key=element==null?null:JavaSourceNavigation.key(element,task);
                        if(key!=null&&!ambiguous.contains(key)){
                            JavaSignatureDocs.Info info=JavaSignatureDocs.read(task,getCurrentPath());
                            if(info!=null){
                                if(info.documentation!=null){docChars[0]+=info.documentation.length();if(docChars[0]>32768)info=new JavaSignatureDocs.Info(null,info.parameterNames);}
                                if(result.containsKey(key)){result.remove(key);ambiguous.add(key);}else result.put(key,info);
                            }
                        }
                    }catch(IOException error){failure[0]=error;}
                    return super.visitMethod(method,ignored);
                }
            }.scan(root,null);
            if(failure[0]!=null)throw failure[0];
        }
        return result;
    }
    private Element elementAt(CompilationUnitTree root, int offset) {
        String source = content.get(root.getSourceFile().toUri().toString());
        if (offset < 0 || offset > source.length()) return null;
        if (offset > 0 && (offset == source.length() || !Character.isJavaIdentifierPart(source.charAt(offset)))
                && Character.isJavaIdentifierPart(source.charAt(offset - 1))) offset--;
        final int position = offset;
        final TreePath[] match = {null}; final long[] width = {Long.MAX_VALUE};
        new TreePathScanner<Void, Void>() {
            @Override public Void scan(Tree tree, Void unused) {
                if (tree == null) return null;
                long start = trees.getSourcePositions().getStartPosition(root, tree);
                long end = trees.getSourcePositions().getEndPosition(root, tree);
                if (start >= 0 && end >= start && start <= position && position < end && namedAt(root, tree, getCurrentPath(), position, source)) {
                    TreePath path = tree == root ? new TreePath(root) : new TreePath(getCurrentPath(), tree);
                    Element element = trees.getElement(path);
                    if (element != null && end - start < width[0]) { width[0] = end - start; match[0] = path; }
                }
                return super.scan(tree, unused);
            }
        }.scan(root, null);
        if (match[0] == null) return null;
        TreePath selected = match[0];
        Element element = trees.getElement(selected);
        if (element instanceof TypeElement) {
            TreePath parent = selected.getParentPath();
            while (parent != null && (parent.getLeaf() instanceof ParameterizedTypeTree || parent.getLeaf() instanceof AnnotatedTypeTree))
                parent = parent.getParentPath();
            if (parent != null && parent.getLeaf() instanceof NewClassTree) {
                Element constructor = trees.getElement(parent);
                if (constructor instanceof ExecutableElement) return constructor;
            }
        }
        return element;
    }
    private boolean namedAt(CompilationUnitTree root, Tree tree, TreePath parent, int position, String source) {
        if (tree instanceof IdentifierTree) {
            String identifier = ((IdentifierTree) tree).getName().toString();
            if (!identifier.equals("super") && !identifier.equals("this")) return true;
            long start = trees.getSourcePositions().getStartPosition(root, tree);
            // Javac inserts super() at the previous constructor body. Its reported
            // identifier range can overlap the next declaration without a source token.
            return start >= 0 && start <= source.length() - identifier.length()
                && source.regionMatches((int)start, identifier, 0, identifier.length());
        }
        if (tree instanceof NewClassTree) {
            long start = trees.getSourcePositions().getStartPosition(root, tree);
            return position >= start && position < start + "new".length();
        }
        if (tree instanceof MemberSelectTree || tree instanceof MemberReferenceTree) {
            String name;
            if (tree instanceof MemberSelectTree) {
                name = ((MemberSelectTree) tree).getIdentifier().toString();
            } else {
                MemberReferenceTree reference = (MemberReferenceTree) tree;
                name = reference.getMode() == MemberReferenceTree.ReferenceMode.NEW ? "new" : reference.getName().toString();
            }
            long end = trees.getSourcePositions().getEndPosition(root, tree);
            return position >= end - name.length() && position < end;
        }
        String name;
        if (tree instanceof ClassTree) name = ((ClassTree) tree).getSimpleName().toString();
        else if (tree instanceof MethodTree) {
            MethodTree method = (MethodTree) tree;
            if (method.getBody() != null && position >= trees.getSourcePositions().getStartPosition(root, method.getBody())) return false;
            name = method.getName().toString();
            // The original FindNameAt uses the enclosing class name for a constructor declaration.
            if (name.equals("<init>") && parent != null && parent.getLeaf() instanceof ClassTree)
                name = ((ClassTree) parent.getLeaf()).getSimpleName().toString();
        } else if (tree instanceof VariableTree) {
            VariableTree variable = (VariableTree) tree;
            if (variable.getInitializer() != null && position >= trees.getSourcePositions().getStartPosition(root, variable.getInitializer())) return false;
            name = variable.getName().toString();
        } else return false;
        int start = position, end = position;
        while (start > 0 && Character.isJavaIdentifierPart(source.charAt(start - 1))) start--;
        while (end < source.length() && Character.isJavaIdentifierPart(source.charAt(end))) end++;
        return name.equals(source.substring(start, end));
    }
    private Location declarationLocation(Element element, TreePath path) {
        Location location = location(path);
        TreePath parent = path.getParentPath();
        if (element.getKind() == ElementKind.CONSTRUCTOR && location.end <= location.start
                && parent != null && parent.getLeaf() instanceof ClassTree)
            return location(parent);
        return location;
    }
    private Location location(TreePath path) {
        CompilationUnitTree root = path.getCompilationUnit();
        return new Location(root.getSourceFile().toUri().getPath(),
            trees.getSourcePositions().getStartPosition(root, path.getLeaf()),
            trees.getSourcePositions().getEndPosition(root, path.getLeaf()));
    }
    private CompilationUnitTree root(File file) throws IOException {
        URI uri = file.getCanonicalFile().toURI();
        for (CompilationUnitTree root : roots) if (root.getSourceFile().toUri().equals(uri)) return root;
        throw new IOException("Document is outside the analyzed module: " + file);
    }
    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Java analysis cancelled");
    }
    @Override public void close() throws IOException { if(apiInformation!=null)apiInformation.close();files.close(); }
}
