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
        Item withSymbol(Element element){this.symbol=element;return this;}
        public Item(String name, String detail, String kind) { this(name, detail, kind, null); }
        Item(String name, String detail, String kind, ImportEdit edit) {
            this.name = name; this.detail = detail; this.kind = kind; this.importEdit = edit;
        }
    }
    public static final class ImportEdit {
        public final int offset;
        public final String name, text;
        ImportEdit(int offset, String name, String text) { this.offset = offset; this.name = name; this.text = text; }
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
        Problem(Diagnostic<? extends JavaFileObject> diagnostic) {
            file = diagnostic.getSource() == null ? "" : diagnostic.getSource().toUri().getPath();
            message = diagnostic.getMessage(Locale.ROOT); code = diagnostic.getCode();
            severity = diagnostic.getKind().name(); start = diagnostic.getStartPosition(); end = diagnostic.getEndPosition();
            line = diagnostic.getLineNumber(); column = diagnostic.getColumnNumber();
        }
        Problem(JavaUnusedThrows.Candidate candidate) {
            file=candidate.root.getSourceFile().toUri().getPath();message=candidate.message();
            code=JavaUnusedThrows.CODE;severity="INFO";start=candidate.start;end=candidate.end;
            line=candidate.root.getLineMap().getLineNumber(start);column=candidate.root.getLineMap().getColumnNumber(start);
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
        ArrayList<Problem> result = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) result.add(new Problem(diagnostic));
        if(includeUnusedThrows)for(JavaUnusedThrows.Candidate candidate:unusedThrows())result.add(new Problem(candidate));
        return result;
    }
    private List<JavaUnusedThrows.Candidate> unusedThrows() {
        if(unusedThrows==null) {
            boolean errors=diagnostics.getDiagnostics().stream().anyMatch(d->d.getKind()==Diagnostic.Kind.ERROR);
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
        CompilationUnitTree root = root(file);
        String text = content.get(root.getSourceFile().toUri().toString());
        if (!"compiler.err.cant.resolve.location".equals(code) || from < 0 || to <= from || to > text.length())
            throw new IOException("Invalid import diagnostic");
        boolean current = false;
        for (Diagnostic<? extends JavaFileObject> diagnostic : diagnostics.getDiagnostics()) {
            checkCancelled();
            if (diagnostic.getKind() == Diagnostic.Kind.ERROR && code.equals(diagnostic.getCode())
                    && diagnostic.getSource() != null && diagnostic.getSource().toUri().equals(root.getSourceFile().toUri())
                    && diagnostic.getStartPosition() == from && diagnostic.getEndPosition() == to) current = true;
        }
        if (!current) throw new IOException("Import diagnostic changed");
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
        if (target[0] == null) throw new IOException("Import identifier changed");
        TreeMap<String, Item> items = new TreeMap<>();
        new JavaImports(task, files, trees, roots, android).addTypes(root, trees.getScope(target[0]), text, start, name, items, true);
        items.values().removeIf(item -> item.importEdit == null);
        return new ArrayList<>(items.values());
    }
    public List<Item> complete(File file, int offset) throws Exception {
        CompilationUnitTree root = root(file); String text = content.get(root.getSourceFile().toUri().toString());
        if (offset < 0 || offset > text.length()) throw new IOException("Invalid completion position");
        JavaImports imports = new JavaImports(task, files, trees, roots, android);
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
            addMembers(new TreePath(path, reference.getQualifierExpression()), scope, prefix, items);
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
        if (path.getLeaf() instanceof IdentifierTree && prefix.codePointCount(0, prefix.length()) >= 2)
            imports.addTypes(root, scope, text, prefixStart, prefix, items);
        if (items.size() > 1000) throw new IOException("Java completion item limit reached");
        return withApiInformation(new ArrayList<>(items.values()));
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
    private void verifyGeneratedEdit(File file,String formatted,String kind)throws Exception {
        verifyGeneratedEdit(file,formatted,kind,null);
    }
    private void verifyGeneratedEdit(File file,String formatted,String kind,String removedProblem)throws Exception {
        verifyGeneratedEdit(file,formatted,kind,removedProblem,false);
    }
    private void verifyGeneratedEdit(File file,String formatted,String kind,String removedProblem,boolean includeUnusedThrows)throws Exception {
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
                        if(count==0)throw new IOException("Generated "+kind+" would introduce a Java error: "+problem.message);
                        existing.put(key,count-1);
                    }
                }
                if(removedProblem!=null&&after>=before)
                    throw new IOException("The edit did not resolve the selected diagnostic");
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
