package com.termux.ide.java;

import java.io.*;
import java.util.*;
import jdkx.lang.model.element.*;
import jdkx.lang.model.type.DeclaredType;
import jdkx.tools.*;
import openjdk.source.tree.*;
import openjdk.source.util.*;
import openjdk.tools.javac.api.BasicJavacTask;
import openjdk.tools.javac.parser.ScannerFactory;
import openjdk.tools.javac.parser.Tokens.Token;
import openjdk.tools.javac.parser.Tokens.TokenKind;

/** Native adaptation of AndroidIDE ImportCompletionProvider/ClassNamesCompletionProvider.
 * Uses the compiler's file manager, symbols and accessibility, including in-memory source units.
 */
final class JavaImports {
    private final JavacTask task;
    private final StandardJavaFileManager files;
    private final Trees trees;
    private final List<CompilationUnitTree> roots;
    private final boolean android;
    private SortedSet<String> inventory;
    JavaImports(JavacTask task, StandardJavaFileManager files, Trees trees, List<CompilationUnitTree> roots, boolean android) {
        this.task = task; this.files = files; this.trees = trees; this.roots = roots; this.android = android;
    }
    /** Null means this position is outside an import; empty means no valid import candidates. */
    List<JavaAnalysis.Item> completeImport(CompilationUnitTree root, String text, int offset) throws Exception {
        if (!boundary(text, offset)) return Collections.emptyList();
        for (ImportTree statement : root.getImports()) {
            long start = trees.getSourcePositions().getStartPosition(root, statement);
            if (start < 0 || start > offset) continue;
            openjdk.tools.javac.parser.Scanner scanner = ScannerFactory.instance(((BasicJavacTask)task).getContext()).newScanner(text, false);
            scanner.nextToken();
            while (scanner.token().kind != TokenKind.EOF && scanner.token().pos < start) scanner.nextToken();
            if (scanner.token().kind != TokenKind.IMPORT) continue;
            int previous = scanner.token().endPos;
            if (offset <= previous) continue;
            scanner.nextToken(); boolean statik = scanner.token().kind == TokenKind.STATIC;
            if (statik) { previous = scanner.token().endPos; if (offset <= previous) return Collections.emptyList(); scanner.nextToken(); }
            StringBuilder qualified = new StringBuilder(); boolean expectName = true, here = true;
            while (scanner.token().pos < offset && scanner.token().kind != TokenKind.EOF) {
                check(); Token token = scanner.token();
                if (token.kind == TokenKind.SEMI) { here = false; break; }
                if (token.kind != TokenKind.IDENTIFIER && token.kind != TokenKind.DOT) { here = false; break; }
                if ((token.kind == TokenKind.IDENTIFIER) != expectName) return Collections.emptyList();
                if (!trivia(text, previous, token.pos)) return Collections.emptyList();
                int end = Math.min(offset, token.endPos);
                String part = text.substring(token.pos, end);
                if (part.indexOf('\\') >= 0) return Collections.emptyList(); // Never splice inside a Unicode escape.
                qualified.append(part); previous = end; expectName = !expectName;
                if (offset <= token.endPos) break;
                scanner.nextToken();
            }
            if (!here) continue;
            // A following declaration/import means the cursor is no longer in this statement.
            Token next = scanner.token();
            if (previous < offset && !trivia(text, previous, offset)) continue;
            if (next.kind != TokenKind.IDENTIFIER && next.kind != TokenKind.DOT && next.kind != TokenKind.SEMI && next.kind != TokenKind.EOF)
                continue;
            String full = qualified.toString(); int dot = full.lastIndexOf('.');
            String parent = dot < 0 ? "" : full.substring(0, dot), prefix = full.substring(dot + 1);
            Scope scope = trees.getScope(new TreePath(new TreePath(root), statement));
            TreeMap<String, JavaAnalysis.Item> result = new TreeMap<>();
            if (!statik && parent.isEmpty() && "static".startsWith(prefix)) put(result, "static", "static import", "KEYWORD", null);
            TypeElement owner = parent.isEmpty() ? null : task.getElements().getTypeElement(parent);
            if (owner != null) {
                if (!accessible(scope, owner)) return new ArrayList<>(result.values());
                for (Element member : task.getElements().getAllMembers(owner)) {
                    check(); boolean type = member instanceof TypeElement;
                    if (!type && (!statik || member.getKind() != ElementKind.METHOD && member.getKind() != ElementKind.FIELD && member.getKind() != ElementKind.ENUM_CONSTANT)) continue;
                    if (statik && !member.getModifiers().contains(Modifier.STATIC)) continue;
                    String name = member.getSimpleName().toString();
                    if (!name.startsWith(prefix) || !trees.isAccessible(scope, member, (DeclaredType)owner.asType())) continue;
                    put(result, name, (statik ? "static " : "") + owner.getQualifiedName() + "." + name, statik ? "STATIC_IMPORT" : member.getKind().name(), null,member);
                }
            } else {
                String base = parent.isEmpty() ? "" : parent + ".";
                for (String name : inventory()) {
                    check(); if (!name.startsWith(base)) continue;
                    String tail = name.substring(base.length()); int split = tail.indexOf('.');
                    String child = split < 0 ? tail : tail.substring(0, split);
                    if (!child.startsWith(prefix) || !identifier(child)) continue;
                    if (split >= 0) put(result, child, base + child, "PACKAGE", null);
                    else {
                        TypeElement type = task.getElements().getTypeElement(name);
                        if (type != null && type.getNestingKind() == NestingKind.TOP_LEVEL && accessible(scope, type))
                            put(result, child, type.getQualifiedName().toString(), type.getKind().name(), null,type);
                    }
                }
            }
            return new ArrayList<>(result.values());
        }
        return null;
    }
    void addTypes(CompilationUnitTree root, Scope scope, String text, int start, String prefix,
                  Map<String, JavaAnalysis.Item> result) throws Exception {
        addTypes(root, scope, text, start, prefix, result, false);
    }
    void addTypes(CompilationUnitTree root, Scope scope, String text, int start, String prefix,
                  Map<String, JavaAnalysis.Item> result, boolean exact) throws Exception {
        String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
        for (String binary : inventory()) {
            check(); String simple = binary.substring(binary.lastIndexOf('.') + 1);
            if (exact ? !simple.equals(prefix) : !simple.startsWith(prefix)) continue;
            TypeElement type = task.getElements().getTypeElement(binary);
            if (type == null || type.getNestingKind() != NestingKind.TOP_LEVEL || !accessible(scope, type)) continue;
            String name = type.getQualifiedName().toString(); simple = type.getSimpleName().toString();
            if (!simple.startsWith(prefix) || conflicts(root, scope, type)) continue;
            String owner = task.getElements().getPackageOf(type).getQualifiedName().toString();
            if (owner.isEmpty() && !pkg.isEmpty()) continue; // Named packages cannot import the unnamed package.
            boolean explicit = false, wildcard = false, competing = false;
            TypeElement lang = task.getElements().getTypeElement("java.lang." + simple);
            if (lang != null && !lang.equals(type)) competing = true;
            for (ImportTree statement : root.getImports()) {
                String existing = statement.getQualifiedIdentifier().toString();
                if (!statement.isStatic() && existing.equals(name)) explicit = true;
                if (!existing.endsWith(".*")) continue;
                String base = existing.substring(0, existing.length() - 2);
                if (!statement.isStatic() && base.equals(owner)) wildcard = true;
                TypeElement other = task.getElements().getTypeElement(base + "." + simple);
                if (other != null && !other.equals(type) && accessible(scope, other)
                        && (!statement.isStatic() || other.getModifiers().contains(Modifier.STATIC))) competing = true;
            }
            boolean imported = explicit || owner.equals(pkg) || (owner.equals("java.lang") || wildcard) && !competing;
            List<String> existingChoices = new ArrayList<>();
            for (Map.Entry<String, JavaAnalysis.Item> choice : result.entrySet()) {
                JavaAnalysis.Item item = choice.getValue();
                if (item.name.equals(simple) && (item.detail.equals(name) || item.detail.startsWith(name + "<"))) existingChoices.add(choice.getKey());
            }
            if (imported && !existingChoices.isEmpty()) continue;
            JavaAnalysis.ImportEdit edit = imported ? null : importEdit(root, text, name);
            if (!imported && edit == null || edit != null && edit.offset > start) continue;
            for (String key : existingChoices) result.remove(key);
            put(result, simple, name, type.getKind().name(), edit,type);
        }
    }
    private boolean conflicts(CompilationUnitTree root, Scope scope, TypeElement candidate) {
        String simple = candidate.getSimpleName().toString(), name = candidate.getQualifiedName().toString();
        for (Tree declaration : root.getTypeDecls()) if (declaration instanceof ClassTree
                && ((ClassTree)declaration).getSimpleName().contentEquals(simple)) {
            Element element = trees.getElement(new TreePath(new TreePath(root), declaration));
            if (!candidate.equals(element)) return true;
        }
        for (ImportTree statement : root.getImports()) {
            String imported = statement.getQualifiedIdentifier().toString();
            if (!imported.endsWith("." + simple) || imported.equals(name)) continue;
            if (!statement.isStatic() || task.getElements().getTypeElement(imported) != null) return true;
        }
        String pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
        TypeElement peer = task.getElements().getTypeElement(pkg.isEmpty() ? simple : pkg + "." + simple);
        if (peer != null && !peer.equals(candidate)) return true;
        for (Scope current = scope; current != null; current = current.getEnclosingScope()) {
            for (Element element : current.getLocalElements()) {
                if (!element.getSimpleName().contentEquals(simple) || candidate.equals(element)) continue;
                if (element.getKind() == ElementKind.TYPE_PARAMETER) return true;
                if (element instanceof TypeElement && ((TypeElement)element).getNestingKind() != NestingKind.TOP_LEVEL) return true;
            }
        }
        if (scope.getEnclosingClass() != null) for (Element member : task.getElements().getAllMembers(scope.getEnclosingClass()))
            if (member instanceof TypeElement && member.getSimpleName().contentEquals(simple) && !member.equals(candidate)) return true;
        return false;
    }
    private boolean accessible(Scope scope, TypeElement type) {
        return type.asType().getKind() != jdkx.lang.model.type.TypeKind.ERROR && trees.isAccessible(scope, type);
    }
    private SortedSet<String> inventory() throws Exception {
        if (inventory != null) return inventory;
        TreeSet<String> result = new TreeSet<>();
        for (CompilationUnitTree root : roots) for (Tree tree : root.getTypeDecls()) {
            if (tree instanceof ClassTree) {
                Element element = trees.getElement(new TreePath(new TreePath(root), tree));
                if (element instanceof TypeElement) result.add(((TypeElement)element).getQualifiedName().toString());
            }
        }
        collect(StandardLocation.CLASS_PATH, result);
        if (android) collect(StandardLocation.PLATFORM_CLASS_PATH, result);
        else if (files.hasLocation(StandardLocation.SYSTEM_MODULES)) {
            for (Set<JavaFileManager.Location> group : files.listLocationsForModules(StandardLocation.SYSTEM_MODULES))
                for (JavaFileManager.Location location : group) collect(location, result);
        } else collect(StandardLocation.PLATFORM_CLASS_PATH, result);
        inventory = Collections.unmodifiableSortedSet(result); return inventory;
    }
    private void collect(JavaFileManager.Location location, Set<String> result) throws Exception {
        if (!files.hasLocation(location)) return;
        int visited = 0;
        for (JavaFileObject file : files.list(location, "", Collections.singleton(JavaFileObject.Kind.CLASS), true)) {
            check(); if (++visited > 100000) throw new IOException("Import class inventory limit reached");
            String name = files.inferBinaryName(location, file);
            if (name != null && !name.endsWith("package-info") && !name.endsWith("module-info")) result.add(name);
            if (result.size() > 100000) throw new IOException("Import class inventory limit reached");
        }
    }
    private JavaAnalysis.ImportEdit importEdit(CompilationUnitTree root, String text, String name) {
        String newline = text.contains("\r\n") ? "\r\n" : "\n";
        int offset;
        // Import and package AST positions include annotations correctly and leave class JavaDoc intact.
        if (!root.getImports().isEmpty()) offset = (int)trees.getSourcePositions().getStartPosition(root, root.getImports().get(0));
        else if (root.getPackage() != null) offset = (int)trees.getSourcePositions().getEndPosition(root, root.getPackage());
        else {
            offset = 0;
            while (offset < text.length()) {
                if (Character.isWhitespace(text.charAt(offset))) { offset++; continue; }
                if (text.startsWith("//", offset)) { int end = text.indexOf('\n', offset + 2); offset = end < 0 ? text.length() : end + 1; continue; }
                if (text.startsWith("/*", offset) && !text.startsWith("/**", offset)) {
                    int end = text.indexOf("*/", offset + 2); if (end < 0) break; offset = end + 2; continue;
                }
                break;
            }
        }
        if (offset < 0 || offset > text.length()) return null;
        String before = offset > 0 && text.charAt(offset - 1) != '\n' ? newline : "";
        String after = root.getImports().isEmpty() ? newline + newline : newline;
        return new JavaAnalysis.ImportEdit(offset, name, before + "import " + name + ";" + after);
    }
    private static void put(Map<String, JavaAnalysis.Item> result, String name, String detail, String kind, JavaAnalysis.ImportEdit edit) throws IOException {
        put(result,name,detail,kind,edit,null);
    }
    private static void put(Map<String,JavaAnalysis.Item> result,String name,String detail,String kind,JavaAnalysis.ImportEdit edit,Element symbol)throws IOException {
        result.putIfAbsent(name + ":" + detail, new JavaAnalysis.Item(name, detail, kind, edit).withSymbol(symbol));
        if (result.size() > 1000) throw new IOException("Java completion item limit reached");
    }
    private static boolean trivia(String text, int start, int end) {
        for (int i = start; i < end;) {
            if (Character.isWhitespace(text.charAt(i))) { i++; continue; }
            if (text.startsWith("//", i)) { int next = text.indexOf('\n', i + 2); if (next < 0 || next >= end) return false; i = next + 1; }
            else if (text.startsWith("/*", i)) { int next = text.indexOf("*/", i + 2); if (next < 0 || next + 2 > end) return false; i = next + 2; }
            else return false;
        }
        return true;
    }
    private static boolean identifier(String text) {
        if (text.isEmpty() || !Character.isJavaIdentifierStart(text.codePointAt(0))) return false;
        for (int i = 0; i < text.length();) { int point = text.codePointAt(i); if (!Character.isJavaIdentifierPart(point)) return false; i += Character.charCount(point); }
        return true;
    }
    private static boolean boundary(String text, int offset) {
        return offset >= 0 && offset <= text.length() && !(offset > 0 && offset < text.length()
            && Character.isHighSurrogate(text.charAt(offset - 1)) && Character.isLowSurrogate(text.charAt(offset)));
    }
    private static void check() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Import completion cancelled");
    }
}
