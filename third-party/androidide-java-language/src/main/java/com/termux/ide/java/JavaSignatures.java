package com.termux.ide.java;

import java.io.*;
import java.util.*;
import jdkx.lang.model.element.*;
import jdkx.lang.model.type.*;
import jdkx.tools.Diagnostic;
import jdkx.tools.JavaFileObject;
import openjdk.source.tree.*;
import openjdk.source.util.*;
import openjdk.tools.javac.api.BasicJavacTask;
import openjdk.tools.javac.parser.ScannerFactory;
import openjdk.tools.javac.parser.Tokens.Token;
import openjdk.tools.javac.parser.Tokens.TokenKind;

/** Native adaptation of AndroidIDE SignatureProvider's scope/member/constructor enumeration.
 * Uses the pinned compiler's lexer and attributed AST; no textual comma counting or disk writes.
 */
final class JavaSignatures {
    private final JavacTask task;
    private final Trees trees;
    private final CompilationUnitTree root;
    private final String source;
    private final int offset;
    private final List<Diagnostic<? extends JavaFileObject>> problems;
    private final List<Token> tokens = new ArrayList<>();
    private int[] close;
    private TreePath invocation;
    private int opening, end;
    private final Map<String, JavaAnalysis.Signature> candidates = new TreeMap<>();
    interface SourceInfo { JavaSignatureDocs.Info read(ExecutableElement method) throws IOException; }
    private final SourceInfo sourceInfo;
    private Element bound;
    private int parameter;

    JavaSignatures(JavacTask task, Trees trees, CompilationUnitTree root, String source, int offset,
            List<Diagnostic<? extends JavaFileObject>> problems, SourceInfo sourceInfo) {
        this.task = task; this.trees = trees; this.root = root; this.source = source; this.offset = offset;
        this.problems = problems; this.sourceInfo=sourceInfo;
    }
    List<JavaAnalysis.Signature> compute() throws Exception {
        if (offset < 0 || offset > source.length()) throw new IOException("Invalid signature position");
        lex();
        new TreePathScanner<Void, Void>() {
            @Override public Void scan(Tree tree, Void unused) { check(); return super.scan(tree, unused); }
            private void consider(Tree tree, Tree target) {
                long afterName = trees.getSourcePositions().getEndPosition(root, target);
                if (afterName < 0) return;
                int index = firstToken(afterName);
                if (index >= tokens.size() || tokens.get(index).kind != TokenKind.LPAREN) return;
                long treeEnd = trees.getSourcePositions().getEndPosition(root, tree);
                int limit = close[index] >= 0 ? tokens.get(close[index]).pos : source.length();
                if (treeEnd >= 0) limit = (int)Math.min(limit, treeEnd);
                if (tokens.get(index).endPos <= offset && offset <= limit
                        && (invocation == null || limit - tokens.get(index).pos < end - tokens.get(opening).pos)) {
                    invocation = getCurrentPath(); opening = index; end = limit;
                }
            }
            @Override public Void visitMethodInvocation(MethodInvocationTree tree, Void unused) {
                consider(tree, tree.getMethodSelect()); return super.visitMethodInvocation(tree, unused);
            }
            @Override public Void visitNewClass(NewClassTree tree, Void unused) {
                consider(tree, tree.getIdentifier()); return super.visitNewClass(tree, unused);
            }
        }.scan(root, null);
        if (invocation == null) return Collections.emptyList();
        Tree leaf = invocation.getLeaf(); bound = trees.getElement(invocation);
        long callStart = trees.getSourcePositions().getStartPosition(root, leaf);
        for (Diagnostic<? extends JavaFileObject> problem : problems) {
            if (problem.getKind() == Diagnostic.Kind.ERROR && problem.getSource() != null
                    && problem.getSource().toUri().equals(root.getSourceFile().toUri())
                    && problem.getPosition() >= callStart && problem.getPosition() <= end) bound = null;
        }
        List<? extends ExpressionTree> arguments = leaf instanceof MethodInvocationTree
            ? ((MethodInvocationTree)leaf).getArguments() : ((NewClassTree)leaf).getArguments();
        parameter = activeParameter(arguments);
        Scope scope = trees.getScope(invocation);
        if (leaf instanceof NewClassTree) {
            TreePath identifier = new TreePath(invocation, ((NewClassTree)leaf).getIdentifier());
            constructors(trees.getTypeMirror(identifier), scope);
        } else {
            ExpressionTree select = ((MethodInvocationTree)leaf).getMethodSelect();
            if (select instanceof MemberSelectTree) {
                MemberSelectTree member = (MemberSelectTree)select;
                TreePath expression = new TreePath(new TreePath(invocation, select), member.getExpression());
                members(trees.getTypeMirror(expression), scope, member.getIdentifier().toString(), trees.getElement(expression) instanceof TypeElement, 0);
            } else if (select instanceof IdentifierTree) {
                String name = ((IdentifierTree)select).getName().toString();
                if (name.equals("this") || name.equals("super")) {
                    TypeElement owner = scope.getEnclosingClass();
                    if (owner != null) constructors(name.equals("this") ? owner.asType() : owner.getSuperclass(), scope);
                } else {
                    boolean staticOnly = staticContext(invocation);
                    Set<TypeElement> visited = new HashSet<>(); boolean lexicalMember = false;
                    for (Scope current = scope; current != null; current = current.getEnclosingScope()) {
                        if (current.getEnclosingMethod() != null && current.getEnclosingMethod().getModifiers().contains(Modifier.STATIC)) staticOnly = true;
                        TypeElement owner = current.getEnclosingClass();
                        if (owner != null && visited.add(owner)) {
                            if (members(owner.asType(), scope, name, staticOnly, 0)) { lexicalMember = true; break; }
                            staticOnly |= owner.getModifiers().contains(Modifier.STATIC);
                        }
                    }
                    // A lexical member name shadows enclosing classes and static imports,
                    // even when a particular overload does not match the current arguments.
                    if (!lexicalMember) for (Scope current = scope; current != null; current = current.getEnclosingScope()) {
                        for (Element element : current.getLocalElements()) {
                            check();
                            if (element.getKind() == ElementKind.METHOD && element.getSimpleName().contentEquals(name)
                                    && element.getModifiers().contains(Modifier.STATIC))
                                add((ExecutableElement)element, (ExecutableType)element.asType());
                        }
                    }
                }
            }
        }
        // javac supplies synthetic callable symbols for cases such as array.clone().
        if (candidates.isEmpty() && bound instanceof ExecutableElement && bound.getKind() == ElementKind.METHOD) {
            Tree select = ((MethodInvocationTree)leaf).getMethodSelect();
            TypeMirror selected = trees.getTypeMirror(new TreePath(invocation, select));
            add((ExecutableElement)bound, selected instanceof ExecutableType ? (ExecutableType)selected : (ExecutableType)bound.asType());
        }
        List<JavaAnalysis.Signature> result = new ArrayList<>(candidates.values());
        result.sort(Comparator.comparing((JavaAnalysis.Signature value) -> !value.active).thenComparing(value -> value.label));
        return result;
    }
    private void lex() {
        openjdk.tools.javac.parser.Scanner scanner = ScannerFactory.instance(((BasicJavacTask)task).getContext()).newScanner(source, false);
        scanner.nextToken();
        while (scanner.token().kind != TokenKind.EOF) { check(); tokens.add(scanner.token()); scanner.nextToken(); }
        close = new int[tokens.size()]; Arrays.fill(close, -1);
        Deque<Integer> stack = new ArrayDeque<>();
        for (int i = 0; i < tokens.size(); i++) {
            if (tokens.get(i).kind == TokenKind.LPAREN) stack.push(i);
            else if (tokens.get(i).kind == TokenKind.RPAREN && !stack.isEmpty()) close[stack.pop()] = i;
        }
    }
    private int firstToken(long position) {
        int lo = 0, hi = tokens.size();
        while (lo < hi) { int middle = (lo + hi) >>> 1; if (tokens.get(middle).pos < position) lo = middle + 1; else hi = middle; }
        return lo;
    }
    private int activeParameter(List<? extends ExpressionTree> arguments) {
        int slot = 0;
        for (int i = opening + 1; i < tokens.size() && tokens.get(i).endPos <= offset && tokens.get(i).pos < end; i++) {
            check(); Token token = tokens.get(i);
            if (token.kind != TokenKind.COMMA) continue;
            boolean insideArgument = false;
            for (ExpressionTree argument : arguments) {
                long start = trees.getSourcePositions().getStartPosition(root, argument);
                long end = trees.getSourcePositions().getEndPosition(root, argument);
                if (start >= 0 && start <= token.pos && token.pos < end) { insideArgument = true; break; }
            }
            if (!insideArgument) slot++;
        }
        return slot;
    }
    private boolean members(TypeMirror type, Scope scope, String name, boolean staticOnly, int depth) throws Exception {
        check(); if (type == null || depth > 16 || type.getKind() == TypeKind.ERROR) return false;
        if (type instanceof TypeVariable) return members(((TypeVariable)type).getUpperBound(), scope, name, staticOnly, depth + 1);
        if (type instanceof IntersectionType) {
            boolean found = false;
            for (TypeMirror bound : ((IntersectionType)type).getBounds()) found |= members(bound, scope, name, staticOnly, depth + 1);
            return found;
        }
        if (!(type instanceof DeclaredType)) return false;
        DeclaredType declared = (DeclaredType)type; boolean found = false;
        for (Element member : task.getElements().getAllMembers((TypeElement)declared.asElement())) {
            check();
            if (member.getKind() != ElementKind.METHOD || !member.getSimpleName().contentEquals(name)
                    || !trees.isAccessible(scope, member, declared)) continue;
            found = true;
            if (!staticOnly || member.getModifiers().contains(Modifier.STATIC))
                add((ExecutableElement)member, (ExecutableType)task.getTypes().asMemberOf(declared, member));
        }
        return found;
    }
    private void constructors(TypeMirror type, Scope scope) throws Exception {
        if (!(type instanceof DeclaredType) || type.getKind() == TypeKind.ERROR) return;
        DeclaredType declared = (DeclaredType)type;
        for (Element member : declared.asElement().getEnclosedElements()) {
            check();
            if (member.getKind() == ElementKind.CONSTRUCTOR && trees.isAccessible(scope, member, declared))
                add((ExecutableElement)member, (ExecutableType)task.getTypes().asMemberOf(declared, member));
        }
    }
    private void add(ExecutableElement method, ExecutableType type) throws IOException {
        List<String> parameters = new ArrayList<>();
        for (TypeMirror p : type.getParameterTypes()) parameters.add(p.toString());
        if (method.isVarArgs() && !parameters.isEmpty()) {
            int last = parameters.size() - 1; String p = parameters.get(last);
            if (p.endsWith("[]")) parameters.set(last, p.substring(0, p.length() - 2) + "...");
        }
        String name = method.getKind() == ElementKind.CONSTRUCTOR ? method.getEnclosingElement().getSimpleName().toString() : method.getSimpleName().toString();
        List<String> variables = new ArrayList<>();
        for (TypeVariable variable : type.getTypeVariables()) {
            String upper = variable.getUpperBound().toString();
            variables.add(variable + (upper.equals("java.lang.Object") ? "" : " extends " + upper));
        }
        String label = (variables.isEmpty() ? "" : "<" + String.join(",", variables) + ">") + name + "(" + String.join(",", parameters) + ")"
            + (method.getKind() == ElementKind.CONSTRUCTOR ? "" : type.getReturnType());
        if (label.length() > 8192) throw new IOException("Signature label limit reached");
        int active = parameters.isEmpty() ? -1 : method.isVarArgs() ? Math.min(parameter, parameters.size() - 1)
            : parameter < parameters.size() ? parameter : -1;
        JavaAnalysis.Signature value = new JavaAnalysis.Signature(label, active, method.equals(bound), parameters);
        JavaSignatureDocs.Info info=sourceInfo.read(method);
        if(info!=null){value.documentation=info.documentation;if(info.parameterNames.size()==parameters.size())value.parameterNames=info.parameterNames;}
        JavaAnalysis.Signature previous = candidates.get(label);
        if (previous == null || value.active) candidates.put(label, value);
        if (candidates.size() > 256) throw new IOException("Signature overload limit reached");
    }
    private static boolean staticContext(TreePath path) {
        for (TreePath p = path; p != null; p = p.getParentPath()) {
            if (p.getLeaf() instanceof MethodTree) return ((MethodTree)p.getLeaf()).getModifiers().getFlags().contains(Modifier.STATIC);
            if (p.getLeaf() instanceof BlockTree && ((BlockTree)p.getLeaf()).isStatic()) return true;
            if (p.getLeaf() instanceof VariableTree && p.getParentPath() != null && p.getParentPath().getLeaf() instanceof ClassTree)
                return ((VariableTree)p.getLeaf()).getModifiers().getFlags().contains(Modifier.STATIC);
            if (p.getLeaf() instanceof ClassTree) return false;
        }
        return false;
    }
    private static void check() {
        if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException("Signature request cancelled");
    }
}
