package com.termux.ide.java;

import java.io.File;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import jdkx.tools.JavaFileObject;
import jdkx.tools.SimpleJavaFileObject;
import openjdk.tools.javac.api.JavacTaskImpl;
import openjdk.tools.javac.code.Flags;
import openjdk.tools.javac.code.Symbol;
import openjdk.tools.javac.comp.ArgumentAttr;
import openjdk.tools.javac.comp.Attr;
import openjdk.tools.javac.comp.AttrContext;
import openjdk.tools.javac.comp.Enter;
import openjdk.tools.javac.comp.Env;
import openjdk.tools.javac.comp.Flow;
import openjdk.tools.javac.parser.JavacParser;
import openjdk.tools.javac.parser.ParserFactory;
import openjdk.tools.javac.parser.Tokens.TokenKind;
import openjdk.tools.javac.tree.EndPosTable;
import openjdk.tools.javac.tree.JCTree;
import openjdk.tools.javac.tree.JCTree.*;
import openjdk.tools.javac.tree.TreeInfo;
import openjdk.tools.javac.tree.TreeMaker;
import openjdk.tools.javac.tree.TreeScanner;
import openjdk.tools.javac.util.Context;
import openjdk.tools.javac.util.Log;
import openjdk.tools.javac.util.JCDiagnostic;
import openjdk.tools.javac.util.Names;
import openjdk.tools.javac.util.Name;
import openjdk.tools.javac.util.Position;

/** Reuses javac symbols for one edited method body and queries inside it. */
final class JavaMethodDiagnostics {
    private final Context context;
    private JCMethodDecl lastMethod;
    private File lastFile;
    private JCCompilationUnit lastUnit;
    private JCClassDecl lastOwner;
    private int edits;

    JavaMethodDiagnostics(JavacTaskImpl task) {
        context = task.getContext();
    }

    Update update(JCCompilationUnit unit, File file, String old, String current,
                                     List<JavaAnalysis.Problem> previous, boolean diagnosticsOnly,
                                     jdkx.tools.DiagnosticCollector<JavaFileObject> diagnostics) throws InterruptedIOException {
        if (edits >= 12 || old.length() > 128 * 1024 || current.length() > 128 * 1024) return null;
        Target target = find(unit, old, current);
        if (target == null || (lastMethod != null && lastMethod != target.method)) return null;
        List<String> oldClasses = localClassNames(target.method.body);
        if (oldClasses == null) return null;
        boolean constructor = TreeInfo.isConstructor(target.method);
        Names names = Names.instance(context);
        JCMethodInvocation delegation = constructor ? explicitDelegation(target.method, names) : null;
        Symbol previousCallee = delegation == null ? null : TreeInfo.symbol(delegation.meth);
        if (delegation != null && !(previousCallee instanceof Symbol.MethodSymbol)) return null;
        long usableDiagnostics = previous.stream().filter(p -> !p.severity.equals("NOTE")).count();
        if (usableDiagnostics >= 96 || (lastMethod == null && hasErrors(previous))) return null;

        int delta = current.length() - old.length();
        int newEnd = target.end + delta;
        String newBody = current.substring(target.start, newEnd);
        if (hasDocOrEscapes(old.substring(target.start, target.end)) || hasDocOrEscapes(newBody)) return null;
        String path = file.getPath();
        List<JavaAnalysis.Problem> stable = new ArrayList<>();
        JavaTriviaEdit positions = JavaTriviaEdit.replacement(old, current, target.start, target.end);
        for (JavaAnalysis.Problem problem : previous) {
            if (path.equals(problem.file)) {
                if (problem.inside(target.start, target.end)) continue;
                if (problem.intersects(target.start, target.end)) return null;
                problem = problem.relocate(positions);
                if (problem == null) return null;
            }
            stable.add(problem);
        }

        JCMethodDecl method = target.method;
        Env<AttrContext> environment = Enter.instance(context).getClassEnv(target.owner.sym);
        if (environment == null) return null;
        Log log = Log.instance(context);
        JavaFileObject newSource = new SimpleJavaFileObject(unit.sourcefile.toUri(), JavaFileObject.Kind.SOURCE) {
            @Override public CharSequence getCharContent(boolean ignored) { return current; }
        };
        JavaFileObject formerSource = log.useSource(newSource);
        boolean stableFileWarning = stable.stream().anyMatch(p -> !p.file.isEmpty()
            && (p.severity.equals("WARNING") || p.severity.equals("MANDATORY_WARNING")));
        int before = diagnostics.getDiagnostics().size();
        log.startPartialReparse();
        try {
            ParserDiagnostics syntax = new ParserDiagnostics(log);
            JavacParser parser;
            JCStatement parsed;
            try {
                parser = ParserFactory.instance(context).newParser(" ".repeat(target.start)
                    + newBody, false, true, false);
                parsed = parser.parseStatement();
            } finally {
                log.popDiagnosticHandler(syntax);
            }
            if (!(parsed instanceof JCBlock) || parser.token().kind != TokenKind.EOF
                || parser.getEndPos(parsed) != newEnd || syntax.overflow) return null;
            if (!syntax.problems.isEmpty()) {
                if (!diagnosticsOnly || !previous.isEmpty()) return null;
                Positions syntaxEnds = new Positions();
                for (JCDiagnostic issue : syntax.problems) {
                    JCDiagnostic.DiagnosticPosition position = issue.getDiagnosticPosition();
                    if (position == null || position.getTree() == null) continue;
                    JCTree tree = position.getTree();
                    int end = parser.getEndPos(tree);
                    if (end >= 0) syntaxEnds.storeEnd(tree, end);
                }
                log.setEndPosTable(newSource, syntaxEnds);
                List<JavaAnalysis.Problem> errors = new ArrayList<>();
                for (JCDiagnostic issue : syntax.problems) {
                    JavaAnalysis.Problem problem = new JavaAnalysis.Problem(issue);
                    if (!SYNTAX_ERRORS.contains(problem.code) || !path.equals(problem.file)
                        || !problem.inside(target.start, newEnd)) return null;
                    errors.add(problem);
                }
                checkCancelled();
                // No tree, input version, or default diagnostic collector was modified.
                edits++;
                return new Update(errors, false);
            }
            JCBlock body = (JCBlock) parsed;
            List<String> newClasses = localClassNames(body);
            if (newClasses == null || (!oldClasses.equals(newClasses)
                && !canChangeLocalClasses(target, oldClasses, newClasses))) return null;
            Name delegationName = delegation == null ? names.empty : TreeInfo.name(delegation.meth);
            if (constructor && TreeInfo.getConstructorInvocationName(body.stats, names) != delegationName)
                return null;
            checkCancelled();

            // Same position translation as the upstream reparser, without retaining obsolete body trees.
            EndPosTable oldEnds = unit.endPositions;
            Positions newEnds = new Positions();
            JCBlock oldBody = method.body;
            new TreeScanner() {
                @Override public void scan(JCTree tree) {
                    if (tree == null || tree == oldBody) return;
                    int end = oldEnds.getEndPos(tree);
                    if (end >= 0) newEnds.storeEnd(tree, end >= target.end ? end + delta : end);
                    if (tree.pos >= target.end) {
                        if (tree instanceof JCVariableDecl) {
                            JCVariableDecl variable = (JCVariableDecl) tree;
                            if (variable.sym != null && variable.sym.pos == tree.pos) variable.sym.pos += delta;
                        }
                        tree.pos += delta;
                    }
                    super.scan(tree);
                }
            }.scan(unit);
            new TreeScanner() {
                @Override public void scan(JCTree tree) {
                    if (tree == null) return;
                    int end = parser.getEndPos(tree);
                    if (end >= 0) newEnds.storeEnd(tree, end);
                    super.scan(tree);
                }
            }.scan(parsed);
            unit.sourcefile = newSource;
            unit.endPositions = newEnds;
            unit.lineMap = Position.makeLineMap(current.toCharArray(), current.length(), true);
            log.setEndPosTable(newSource, newEnds);
            if (!oldClasses.isEmpty()) Enter.instance(context).unenter(unit, oldBody);
            method.body = body;
            ArgumentAttr.LocalCacheContext arguments = ArgumentAttr.instance(context).withLocalCacheContext();
            try {
                Attr.instance(context).attribStat(method, environment);
            } finally {
                arguments.leave();
            }
            if (delegation != null) {
                JCMethodInvocation rebound = explicitDelegation(method, names);
                Symbol callee = rebound == null ? null : TreeInfo.symbol(rebound.meth);
                // The unmodified constructor graph was already checked by full javac.
                // A different overload can change that graph or propagate errors outside this body.
                if (callee == null || callee.baseSymbol() != previousCallee.baseSymbol()) return null;
            }
            if (log.nerrors == 0) {
                TreeMaker make = TreeMaker.instance(context);
                JCClassDecl owner = target.owner;
                // A constructor's definite assignment depends on the fields and initializers.
                JCClassDecl region = constructor ? owner : methodRegion(make, owner, method);
                Flow.instance(context).reanalyzeMethod(make, region);
            }
            checkCancelled();
            // With an error, cold javac can skip flow or later compilation units.
            if (log.nerrors != 0 && stableFileWarning) return null;
            List<jdkx.tools.Diagnostic<? extends JavaFileObject>> recorded = diagnostics.getDiagnostics();
            if (recorded.size() - before >= 96 || stable.size() + recorded.size() - before >= 100) return null;
            for (int i = before; i < recorded.size(); i++) {
                JavaAnalysis.Problem problem = new JavaAnalysis.Problem(recorded.get(i));
                if (!path.equals(problem.file) || !problem.inside(target.start, newEnd)) return null;
                stable.add(problem);
            }
            lastMethod = method;
            lastFile = file;
            lastUnit = unit;
            lastOwner = target.owner;
            edits++;
            return new Update(stable, true);
        } finally {
            log.endPartialReparse();
            log.useSource(formerSource);
        }
    }

    static boolean hasErrors(List<JavaAnalysis.Problem> problems) {
        return problems.stream().anyMatch(p -> p.severity.equals("ERROR"));
    }

    private static Target find(JCCompilationUnit unit, String old, String current) {
        int prefix = 0;
        int limit = Math.min(old.length(), current.length());
        while (prefix < limit && old.charAt(prefix) == current.charAt(prefix)) prefix++;
        if (prefix == old.length() && prefix == current.length()) return null;
        int suffix = 0;
        while (suffix < limit - prefix && old.charAt(old.length() - 1 - suffix) == current.charAt(current.length() - 1 - suffix)) suffix++;
        int end = old.length() - suffix;
        for (JCTree type : unit.defs) {
            if (!(type instanceof JCClassDecl)) continue;
            JCClassDecl owner = (JCClassDecl) type;
            if (owner.sym == null || (owner.sym.flags() & (Flags.INTERFACE | Flags.ENUM | Flags.RECORD)) != 0) continue;
            for (JCTree member : owner.defs) {
                if (!(member instanceof JCMethodDecl)) continue;
                JCMethodDecl method = (JCMethodDecl) member;
                if (method.body == null || method.sym == null
                    || (method.sym.flags() & (Flags.SYNTHETIC | Flags.GENERATEDCONSTR)) != 0) continue;
                int start = method.body.pos, finish = unit.endPositions.getEndPos(method.body);
                if (start < 0 || finish <= start + 1 || finish > old.length()) continue;
                if (old.charAt(start) == '{' && old.charAt(finish - 1) == '}' && start < prefix && end < finish)
                    return new Target(owner, method, start, finish);
            }
        }
        return null;
    }

    boolean canQuery(File file, int offset) {
        if (!file.equals(lastFile)) return false;
        for (JCTree member : lastOwner.defs) {
            if (!(member instanceof JCMethodDecl)) continue;
            JCMethodDecl method = (JCMethodDecl) member;
            if (method.body != null && method.sym != null
                && (method.sym.flags() & (Flags.SYNTHETIC | Flags.GENERATEDCONSTR)) == 0
                && method.body.pos < offset && offset < lastUnit.endPositions.getEndPos(method.body)) {
                return true;
            }
        }
        return false;
    }

    private static JCMethodInvocation explicitDelegation(JCMethodDecl method, Names names) {
        JCMethodInvocation call = TreeInfo.firstConstructorCall(method);
        if (call == null) return null;
        Name name = TreeInfo.name(call.meth);
        if (name == names._this || (name == names._super && call.pos != method.body.pos))
            return call;
        return null;
    }

    private static boolean canChangeLocalClasses(Target target, List<String> oldNames, List<String> newNames) {
        // Named, non-colliding local classes can be unentered and re-entered without
        // renumbering symbols belonging to other methods. Anonymous names share an index.
        if (oldNames.contains("") || newNames.contains("")) return false;
        Set<String> affected = new HashSet<>(oldNames);
        if (affected.size() != oldNames.size() || new HashSet<>(newNames).size() != newNames.size()) return false;
        affected.addAll(newNames);
        class OtherClasses extends TreeScanner {
            boolean overlap;
            @Override public void scan(JCTree tree) {
                if (!overlap && tree != target.method) super.scan(tree);
            }
            @Override public void visitClassDef(JCClassDecl tree) {
                if (affected.contains(tree.name.toString())) overlap = true;
                super.visitClassDef(tree);
            }
        }
        OtherClasses check = new OtherClasses();
        check.scan(target.owner);
        return !check.overlap;
    }

    private static JCClassDecl methodRegion(TreeMaker make, JCClassDecl owner, JCMethodDecl method) {
        JCClassDecl region = make.at(owner.pos).ClassDef(owner.mods, owner.name, owner.typarams,
            owner.extending, owner.implementing, openjdk.tools.javac.util.List.of(method));
        region.sym = owner.sym;
        region.type = owner.type;
        return region;
    }

    private static boolean hasDocOrEscapes(String body) {
        return body.contains("/**") || body.contains("\\u");
    }

    private static List<String> localClassNames(JCTree body) {
        class Check extends TreeScanner {
            final List<String> names = new ArrayList<>();
            boolean valid = true;
            @Override public void scan(JCTree tree) {
                if (valid && tree != null) super.scan(tree);
            }
            @Override public void visitClassDef(JCClassDecl tree) {
                if (names.size() >= 16) {
                    valid = false;
                    return;
                }
                names.add(tree.name.toString());
                super.visitClassDef(tree);
            }
            @Override public void visitErroneous(JCErroneous tree) { valid = false; }
        }
        Check check = new Check();
        check.scan(body);
        return check.valid ? check.names : null;
    }

    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Java analysis cancelled");
    }

    private static final Set<String> SYNTAX_ERRORS = Set.of(
        "compiler.err.expected", "compiler.err.illegal.start.of.expr", "compiler.err.not.stmt");

    private static final class ParserDiagnostics extends Log.DiagnosticHandler {
        final List<JCDiagnostic> problems = new ArrayList<>();
        boolean overflow;

        ParserDiagnostics(Log log) { install(log); }

        @Override public void report(JCDiagnostic issue) {
            if (problems.size() < 8) problems.add(issue);
            else overflow = true;
        }
    }

    static final class Update {
        final List<JavaAnalysis.Problem> problems;
        final boolean applied;

        Update(List<JavaAnalysis.Problem> problems, boolean applied) {
            this.problems = problems;
            this.applied = applied;
        }
    }

    private static final class Target {
        final JCClassDecl owner;
        final JCMethodDecl method;
        final int start, end;
        Target(JCClassDecl owner, JCMethodDecl method, int start, int end) {
            this.owner = owner;
            this.method = method;
            this.start = start;
            this.end = end;
        }
    }

    private static final class Positions implements EndPosTable {
        private final IdentityHashMap<JCTree, Integer> ends = new IdentityHashMap<>();
        @Override public int getEndPos(JCTree tree) { return ends.getOrDefault(tree, Position.NOPOS); }
        @Override public void storeEnd(JCTree tree, int end) { ends.put(tree, end); }
        @Override public int replaceTree(JCTree old, JCTree replacement) {
            int end = getEndPos(old);
            if (end >= 0) {
                ends.remove(old);
                storeEnd(replacement, end);
            }
            return end;
        }
    }
}
