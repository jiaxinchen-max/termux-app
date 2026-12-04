package com.termux.ui.ide;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Recognizes source-defined JNI registrations and resolves local functions using Ctags. */
final class IdeJniRegistrations {
    private static final Pattern POINTER = Pattern.compile("(?:::)?(?:[A-Za-z_$][\\w$]*::)*[A-Za-z_$][\\w$]*");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][\\w$]*");
    private static final Pattern CLASS = Pattern.compile("[\\p{javaJavaIdentifierPart}]+(?:/[\\p{javaJavaIdentifierPart}]+)*");
    private static final int LIMIT = 128;
    private static final int MAX_TOKENS = 180_000;
    private static final int MAX_MACRO_BODY = 2048;
    private static final Pattern DIRECTIVE = Pattern.compile("#\\s*(\\w+)\\s*(.*)", Pattern.DOTALL);
    private static final Pattern DEFINE = Pattern.compile("([A-Za-z_$][\\w$]*)(?:\\(([^()]*)\\))?(.*)", Pattern.DOTALL);
    private static final Pattern STRING = Pattern.compile("\"([^\"\\\\\\r\\n]*)\"");
    private static final Pattern JNI_MACRO_CALL = Pattern.compile("(.+?)(->|\\.)(RegisterNatives|FindClass)\\((.*)\\)");
    private static final Pattern INTEGER = Pattern.compile("\\+?(?:0[xX][0-9a-fA-F]+|[0-9]+)");

    static final class Binding {
        final String owner, method, descriptor, pointer;
        final IdeSymbolOutline.Symbol function;
        final int pointerStart, pointerEnd, symbolOffset;
        final File rowFile;
        final String rowSource;

        Binding(String owner, Row row, IdeSymbolOutline.Symbol function) {
            this.owner = owner;
            method = row.method;
            descriptor = row.descriptor;
            pointer = row.pointer;
            this.function = function;
            pointerStart = row.pointerStart;
            pointerEnd = row.pointerEnd;
            symbolOffset = row.symbolOffset;
            rowFile = row.file;
            rowSource = row.source;
        }

        boolean names(IdeSymbolOutline.Symbol symbol) {
            return namesFunction(pointer, symbol);
        }
    }

    static final class Token {
        final String text;
        final int offset, scope;
        final boolean conditional;
        int mate = -1;

        Token(String text, int offset, int scope, boolean conditional) {
            this.text = text; this.offset = offset; this.scope = scope; this.conditional = conditional;
        }
    }

    static final class Row {
        final String method, descriptor, pointer;
        final int pointerStart, pointerEnd, symbolOffset;
        final File file;
        final String source;

        Row(String method, String descriptor, String pointer, int pointerStart, int pointerEnd, int symbolOffset) {
            this(method, descriptor, pointer, pointerStart, pointerEnd, symbolOffset, null, null);
        }

        private Row(String method, String descriptor, String pointer, int pointerStart, int pointerEnd, int symbolOffset,
                    File file, String source) {
            this.method = method; this.descriptor = descriptor; this.pointer = pointer;
            this.pointerStart = pointerStart; this.pointerEnd = pointerEnd;
            this.symbolOffset = symbolOffset;
            this.file = file;
            this.source = source;
        }

        Row from(File file, String source) {
            return new Row(method, descriptor, pointer, pointerStart, pointerEnd, symbolOffset, file, source);
        }

        boolean contains(int caret) { return caret >= pointerStart && caret < pointerEnd; }

        boolean names(IdeSymbolOutline.Symbol symbol) { return namesFunction(pointer, symbol); }
    }

    static final class Table {
        final int index, offset, writesStart;
        final String name;
        final List<Row> rows;

        Table(int index, int offset, String name, List<Row> rows) {
            this(index, offset, name, rows, -1);
        }

        Table(int index, int offset, String name, List<Row> rows, int writesStart) {
            this.index = index; this.offset = offset; this.name = name; this.rows = rows; this.writesStart = writesStart;
        }
    }

    static final class Call {
        final String owner, tableName, count;
        final int tableOffset;
        final Table local;

        Call(String owner, String tableName, String count, int tableOffset, Table local) {
            this.owner = owner; this.tableName = tableName; this.count = count;
            this.tableOffset = tableOffset; this.local = local;
        }

        String simpleTableName() { return tableName.substring(tableName.lastIndexOf(':') + 1); }
    }

    private List<Token> tokens;
    private final Map<String, List<Macro>> macros = new LinkedHashMap<>();
    private final Map<Integer, Macro> imported;
    private final Map<Integer, IdeJniTableFlow.Helper> helpers;
    final Map<Integer, String> unresolvedHelpers = new LinkedHashMap<>();
    private final boolean catalogue;
    private final List<Integer> directives = new ArrayList<>();
    private int conditionalDepth;
    final List<Table> tables = new ArrayList<>();
    final List<Call> calls = new ArrayList<>();

    private IdeJniRegistrations(String source, Map<Integer, Macro> imported, Map<Integer, IdeJniTableFlow.Helper> helpers,
                                boolean catalogue) {
        this.imported = imported;
        this.helpers = helpers;
        this.catalogue = catalogue;
        tokens = catalogue || !imported.isEmpty() || source.contains("RegisterNatives") || source.contains("JNINativeMethod")
            ? tokenize(source, this) : Collections.emptyList();
        if (!catalogue) {
            scan();
            macros.clear();
        }
        directives.clear();
        tokens = Collections.emptyList();
    }

    static IdeJniRegistrations inspect(String source) { return inspect(source, Collections.emptyMap()); }

    static IdeJniRegistrations inspect(String source, Map<Integer, Macro> imported) {
        return inspect(source, imported, Collections.emptyMap());
    }

    static IdeJniRegistrations inspect(String source, Map<Integer, Macro> imported, Map<Integer, IdeJniTableFlow.Helper> helpers) {
        return new IdeJniRegistrations(source, imported, helpers, false);
    }

    static IdeJniTableFlow.Helper helperDefinition(File file, String text, int offset, String name) {
        IdeJniRegistrations parser = inspect("");
        parser.tokens = tokenize(text, parser);
        IdeJniTableFlow flow = new IdeJniTableFlow(parser.tokens, (from, to) -> {
            Row row = parser.assignmentRow(from, to);
            return row == null ? null : row.from(file, text);
        }, Collections.emptyMap(), new LinkedHashMap<>());
        return flow.helperAtOffset(offset, name);
    }

    static Map<String, Boolean> headerCandidates(String source) {
        IdeJniRegistrations header = new IdeJniRegistrations(source, Collections.emptyMap(), Collections.emptyMap(), true);
        Map<String, Boolean> result = new LinkedHashMap<>();
        for (List<Macro> definitions : header.macros.values()) {
            for (Macro macro : definitions) {
                if (macro.parameters == null) continue;
                boolean wrapper = macro.body.contains("RegisterNatives");
                if (wrapper || macro.body.startsWith("{") || macro.body.contains("sizeof")
                        || macro.body.contains("std::size"))
                    result.merge(macro.name, wrapper, (previous, next) -> previous || next);
            }
        }
        return result;
    }

    static Map<Integer, String> macroUses(String source, Set<String> candidates, int limit) {
        Map<Integer, String> result = new LinkedHashMap<>();
        List<Token> code = tokenize(source, null, true);
        for (int i = 0; i + 1 < code.size(); i++) {
            Token token = code.get(i);
            if (candidates.contains(token.text) && code.get(i + 1).text.equals("(")) {
                result.put(token.offset, token.text);
                if (result.size() == limit) break;
            }
        }
        return result;
    }

    static Macro headerDefinition(String source, int offset, String expected) {
        if (!source.regionMatches(offset, expected, 0, expected.length())) return null;
        int start = offset;
        while (start > 0 && source.charAt(start - 1) != '\n' && source.charAt(start - 1) != '\r') start--;
        if (!source.substring(start, offset).matches("\\h*#\\h*define\\h+")) return null;
        int end = directiveEnd(source, offset);
        if (end - offset > MAX_MACRO_BODY * 2) return null;
        Macro macro = definition(DEFINE.matcher(joinLines(source.substring(offset, end))), 0, true);
        return macro != null && macro.parameters != null && expected.equals(macro.name) ? macro : null;
    }

    static List<Binding> find(String source, List<IdeSymbolOutline.Symbol> symbols) {
        if (!source.contains("RegisterNatives") || !source.contains("JNINativeMethod")) return Collections.emptyList();
        return inspect(source).localBindings(symbols);
    }

    List<Binding> localBindings(List<IdeSymbolOutline.Symbol> symbols) {
        List<Binding> result = new ArrayList<>();
        for (Call call : calls) {
            if (call.local == null) continue;
            for (Binding binding : bind(call, call.local, symbols)) {
                result.add(binding);
                if (result.size() == LIMIT) return result;
            }
        }
        return result;
    }

    static List<Binding> bind(Call call, Table table, List<IdeSymbolOutline.Symbol> symbols) {
        List<Binding> result = new ArrayList<>();
        int count = count(call, table);
        if (table.writesStart >= 0 && table.rows.subList(0, count).contains(null)) return result;
        for (int index = 0; index < count; index++) {
            Row row = table.rows.get(index);
            if (row != null) result.add(new Binding(call.owner, row, row.file == null ? function(row.pointer, symbols) : null));
        }
        return result;
    }

    private void scan() {
        for (int i = 0; i < tokens.size(); i++) {
            if (Thread.currentThread().isInterrupted()) break;
            if (at(i, "JNINativeMethod")) {
                if (tables.size() < LIMIT) {
                    Table table = table(i);
                    if (table != null) tables.add(table);
                }
            } else if (calls.size() < LIMIT && at(i + 1, "(")) {
                if (at(i, "RegisterNatives")) {
                    List<int[]> arguments = jniArguments(i, 3);
                    if (!arguments.isEmpty()) {
                        int[] count = unparenthesized(arguments.get(2));
                        register(i, owner(arguments.get(0), i), arguments.get(1), compact(arguments.get(2)),
                            tokens.get(count[0]).offset, receiverStart(i));
                    }
                } else {
                    registerMacro(i);
                }
            }
        }
    }

    private void register(int index, String owner, int[] reference, String count, int countOffset, int callStart) {
        if (owner == null) return;
        int nameEnd = reference[1] - 1;
        String tableName = compact(reference);
        if (tableName.startsWith("&") && tableName.endsWith("[0]")) {
            tableName = tableName.substring(1, tableName.length() - 3);
            nameEnd -= 3;
        }
        if (!POINTER.matcher(tableName).matches()) return;
        int tableOffset = tokens.get(nameEnd).offset;
        Table selected = null;
        for (Table table : tables) {
            if (!table.name.equals(tableName) || !visible(table.index, index)) continue;
            if (selected != null) return;
            selected = table;
        }
        boolean full = arrayLength(count, tableName, countOffset);
        if (full) count = "std::size(" + tableName + ")";
        if (selected != null && selected.writesStart >= 0) {
            if (at(callStart - 1, "return")) callStart--;
            List<Token> size = full ? Collections.emptyList() : tokenize(count, null);
            for (IdeJniTableFlow.State path : assemble(selected, callStart)) {
                Integer length = full ? Integer.valueOf(selected.rows.size()) : IdeJniTableFlow.integerExpression(size, path);
                if (length == null || length <= 0 || length > path.rows.size()
                        || path.rows.subList(0, length).contains(null)) continue;
                Table assembled = new Table(selected.index, selected.offset, selected.name, path.rows, selected.writesStart);
                calls.add(new Call(owner, tableName, Integer.toString(length), tableOffset, assembled));
                if (calls.size() == LIMIT) break;
            }
        } else {
            calls.add(new Call(owner, tableName, count, tableOffset, selected));
        }
    }

    private void registerMacro(int index) {
        int offset = tokens.get(index).offset;
        Macro macro = macroAt(tokens.get(index).text, offset);
        if (macro == null || !macro.body.contains("RegisterNatives")) return;
        String body = unwrap(macro.body);
        if (body.startsWith("do{") && body.endsWith(";}while(0)"))
            body = body.substring(3, body.length() - ";}while(0)".length());
        MacroCall registration = macroCall(body, "RegisterNatives", 3);
        if (registration == null) return;
        List<int[]> arguments = fields(index + 1);
        if (arguments.size() != macro.parameters.size()) return;
        int[] env = macroArgument(macro, arguments, registration.receiver);
        String tableParameter = registration.arguments.get(1);
        int[] table = macroArgument(macro, arguments, tableParameter);
        if (env == null || !IDENTIFIER.matcher(compact(env)).matches() || table == null) return;

        String classExpression = registration.arguments.get(0);
        int[] clazz = macroArgument(macro, arguments, classExpression);
        String owner;
        if (clazz != null) {
            owner = owner(clazz, index);
        } else {
            MacroCall find = macroCall(classExpression, "FindClass", 1);
            if (find == null || !registration.receiver.equals(find.receiver)) return;
            String expression = find.arguments.get(0);
            int[] className = macroArgument(macro, arguments, expression);
            owner = className == null ? quoted(expression) : literal(className);
            if (owner == null || !CLASS.matcher(owner).matches()) return;
        }
        String count = registration.arguments.get(2);
        int[] value = macroArgument(macro, arguments, count);
        int countOffset = offset;
        if (value != null) {
            count = compact(value);
            countOffset = tokens.get(value[0]).offset;
        } else if (!INTEGER.matcher(count).matches()) {
            String name = compact(table);
            if (!POINTER.matcher(name).matches() || !arrayLength(count, tableParameter, offset)) return;
            count = "std::size(" + name + ")";
        }
        register(index, owner, table, count, countOffset, index);
    }

    private int[] macroArgument(Macro macro, List<int[]> arguments, String parameter) {
        int index = macro.parameters.indexOf(parameter);
        if (index < 0) return null;
        return unparenthesized(arguments.get(index));
    }

    private int[] unparenthesized(int[] range) {
        int start = range[0], end = range[1];
        while (end - start > 2 && at(start, "(") && tokens.get(start).mate == end - 1) { start++; end--; }
        return new int[] {start, end};
    }

    private static final class MacroCall {
        final String receiver;
        final List<String> arguments;

        MacroCall(String receiver, List<String> arguments) {
            this.receiver = receiver; this.arguments = arguments;
        }
    }

    private static MacroCall macroCall(String expression, String method, int count) {
        Matcher call = JNI_MACRO_CALL.matcher(unwrap(expression));
        if (!call.matches() || !method.equals(call.group(3))) return null;
        String receiver = unwrap(call.group(1));
        boolean explicit = receiver.startsWith("*");
        if (explicit) receiver = unwrap(receiver.substring(1));
        if (!IDENTIFIER.matcher(receiver).matches() || !explicit && !"->".equals(call.group(2))) return null;
        List<Token> parameters = tokenize("(" + call.group(4) + ")", null);
        if (parameters.isEmpty() || parameters.get(0).mate != parameters.size() - 1) return null;
        List<String> arguments = new ArrayList<>();
        for (int[] range : fields(parameters, 0)) arguments.add(unwrap(compact(parameters, range)));
        if (explicit) {
            if (arguments.size() != count + 1 || !receiver.equals(arguments.get(0))) return null;
            arguments.remove(0);
        }
        return arguments.size() == count ? new MacroCall(receiver, arguments) : null;
    }

    private Table table(int index) {
        int name = at(index + 1, "const") ? index + 2 : index + 1;
        if (!identifier(name) || !at(name + 1, "[")) return null;
        int end = tokens.get(name + 1).mate;
        if (end < 0) return null;
        Table runtime = runtimeDeclaration(index, name, end);
        if (runtime != null) return runtime;
        if (!at(end + 1, "=") || !at(end + 2, "{")) return null;
        List<Row> rows = new ArrayList<>();
        for (int[] entry : fields(end + 2)) {
            if (rows.size() == LIMIT) return null;
            if (at(entry[0], "{") && tokens.get(entry[0]).mate == entry[1] - 1) {
                rows.add(literalRow(entry[0]));
            } else {
                Row row = macroRow(entry);
                if (row == null) return null;
                rows.add(row);
            }
        }
        return rows.isEmpty() ? null : new Table(index, tokens.get(name).offset, tokens.get(name).text, rows);
    }

    private Table runtimeDeclaration(int index, int name, int end) {
        if (name != index + 1 || end != name + 3 || tokens.get(index).scope < 0
                || !at(index - 1, "{") && !at(index - 1, ";") && !at(index - 1, "}")) return null;
        int capacity = integer(tokens.get(name + 2).text);
        if (capacity < 1 || capacity > LIMIT) return null;
        int next = end + 1;
        if (at(next, "=")) next++;
        if (at(next, "{")) {
            int close = tokens.get(next).mate;
            if (close != next + 1 && (close != next + 2 || !at(next + 1, "0"))) return null;
            next = close + 1;
        } else if (next != end + 1) return null;
        if (!at(next, ";")) return null;
        return new Table(index, tokens.get(name).offset, tokens.get(name).text,
            Collections.nCopies(capacity, null), next + 1);
    }

    private List<IdeJniTableFlow.State> assemble(Table declaration, int callStart) {
        Token start = tokens.get(declaration.index), call = tokens.get(callStart);
        if (start.scope != call.scope || start.conditional || call.conditional) return Collections.emptyList();
        for (int directive : directives) {
            if (directive > start.offset && directive < call.offset) return Collections.emptyList();
        }
        if (declaration.writesStart > callStart) return Collections.emptyList();
        return new IdeJniTableFlow(tokens, this::assignmentRow, helpers, unresolvedHelpers)
            .evaluate(declaration.writesStart, callStart, declaration.name, declaration.rows);
    }

    private Row assignmentRow(int value, int end) {
        if (at(value, "JNINativeMethod")) value++;
        else if (at(value, "(") && at(value + 1, "JNINativeMethod") && at(value + 2, ")")) value += 3;
        if (value >= end) return null;
        if (at(value, "{") && tokens.get(value).mate == end - 1) return literalRow(value);
        return macroRow(new int[] {value, end});
    }

    private Row literalRow(int brace) {
        List<int[]> values = fields(brace);
        if (values.size() != 3) return null;
        int[] pointer = values.get(2);
        int symbol = at(pointer[1] - 1, ")") ? pointer[1] - 2 : pointer[1] - 1;
        return row(literal(values.get(0)), literal(values.get(1)), pointerTarget(compact(pointer)), pointer, tokens.get(symbol).offset);
    }

    private Row macroRow(int[] entry) {
        Macro macro = macroFor(entry);
        if (macro == null || !macro.body.startsWith("{") || !macro.body.endsWith("}")) return null;
        List<int[]> arguments = fields(entry[0] + 1);
        if (arguments.size() != macro.parameters.size()) return null;
        String[] values = macro.body.substring(1, macro.body.length() - 1).split(",", -1);
        if (values.length != 3) return null;
        String method = macroString(macro, values[0], arguments);
        String descriptor = macroString(macro, values[1], arguments);
        String expression = pointerTarget(values[2]);
        int param = macro.parameters.indexOf(expression);
        if (param >= 0) {
            int[] pointer = arguments.get(param);
            return row(method, descriptor, pointerTarget(compact(pointer)), pointer, tokens.get(pointer[1] - 1).offset);
        }
        // A pasted name has no reference token for clangd. Use the invocation for reverse navigation.
        if (!expression.contains("##")) return null;
        StringBuilder target = new StringBuilder();
        for (String part : expression.split("##", -1)) {
            int argument = macro.parameters.indexOf(part);
            String token = argument < 0 ? part : compact(arguments.get(argument));
            if (!token.matches("[\\w$]+")) return null;
            target.append(token);
        }
        return row(method, descriptor, target.toString(), entry, -1);
    }

    private String macroString(Macro macro, String expression, List<int[]> arguments) {
        if (expression.startsWith("#")) {
            int parameter = macro.parameters.indexOf(expression.substring(1));
            if (parameter < 0) return null;
            String token = compact(arguments.get(parameter));
            return IDENTIFIER.matcher(token).matches() ? token : null;
        }
        int parameter = macro.parameters.indexOf(expression);
        if (parameter >= 0) return literal(arguments.get(parameter));
        return quoted(expression);
    }

    private static String quoted(String expression) {
        Matcher quoted = STRING.matcher(expression);
        return quoted.matches() ? quoted.group(1) : null;
    }

    private Row row(String method, String descriptor, String target, int[] range, int symbolOffset) {
        if (method == null || descriptor == null || !POINTER.matcher(target).matches()) return null;
        Token first = tokens.get(range[0]), last = tokens.get(range[1] - 1);
        return new Row(method, descriptor, target, first.offset, last.offset + last.text.length(), symbolOffset);
    }

    private static String pointerTarget(String expression) {
        return expression.replaceFirst("^reinterpret_cast<void\\*>\\((.*)\\)$", "$1")
            .replaceFirst("^\\(void\\*\\)", "").replaceFirst("^&", "");
    }

    private boolean arrayLength(String expression, String tableName, int offset) {
        if (expression.length() > MAX_MACRO_BODY) return false;
        String body = unwrap(expression), param = tableName;
        if (body.equals("std::size(" + tableName + ")")) return true;
        int open = body.indexOf('(');
        if (open > 0 && body.endsWith(")") && tableName.equals(unwrap(body.substring(open + 1, body.length() - 1)))) {
            Macro macro = macroAt(body.substring(0, open), offset);
            if (macro != null && macro.parameters.size() == 1) {
                param = macro.parameters.get(0);
                body = unwrap(macro.body);
            }
        }
        if (body.startsWith("(int)") || body.startsWith("(jint)")) body = unwrap(body.substring(body.indexOf(')') + 1));
        if (body.equals("std::size(" + param + ")")) return true;
        String size = "sizeof(" + param + ")";
        String parens = "sizeof((" + param + "))";
        return (body.startsWith(size + "/") || body.startsWith(parens + "/"))
                && (body.endsWith("/sizeof(" + param + "[0])") || body.endsWith("/sizeof((" + param + ")[0])")
                    || body.endsWith("/sizeof(*" + param + ")") || body.endsWith("/sizeof(JNINativeMethod)"))
                && body.indexOf('/') == body.lastIndexOf('/');
    }

    private static String unwrap(String expression) {
        while (expression.startsWith("(")) {
            int depth = 1, close = 1;
            for (; close < expression.length(); close++) {
                char ch = expression.charAt(close);
                if (ch == '(') depth++;
                else if (ch == ')' && --depth == 0) break;
            }
            if (close != expression.length() - 1) break;
            expression = expression.substring(1, expression.length() - 1);
        }
        return expression;
    }

    private Macro macroFor(int[] range) {
        int start = range[0];
        if (!at(start + 1, "(") || tokens.get(start + 1).mate != range[1] - 1) return null;
        Token identifier = tokens.get(start);
        return macroAt(identifier.text, identifier.offset);
    }

    private Macro macroAt(String name, int offset) {
        Macro resolved = imported.get(offset);
        if (resolved != null && name.equals(resolved.name)) return resolved;
        List<Macro> definitions = macros.get(name);
        if (definitions == null) return null;
        for (int i = definitions.size() - 1; i >= 0; i--) {
            Macro macro = definitions.get(i);
            if (macro.offset < offset) return macro.parameters == null ? null : macro;
        }
        return null;
    }

    static final class Macro {
        final int offset;
        final List<String> parameters;
        final String name, body;

        Macro(String name, int offset, List<String> parameters, String body) {
            this.name = name; this.offset = offset; this.parameters = parameters; this.body = body;
        }
    }

    private void directive(String text, int offset) {
        directives.add(offset);
        Matcher directive = DIRECTIVE.matcher(joinLines(text));
        if (!directive.matches()) return;
        switch (directive.group(1)) {
            case "if": case "ifdef": case "ifndef": conditionalDepth++; return;
            case "endif": conditionalDepth = Math.max(0, conditionalDepth - 1); return;
            case "define": case "undef": break;
            default: return;
        }
        Macro macro = definition(DEFINE.matcher(directive.group(2)), offset,
            "define".equals(directive.group(1)) && (catalogue || conditionalDepth == 0));
        if (macro != null) macros.computeIfAbsent(macro.name, key -> new ArrayList<>()).add(macro);
    }

    private static Macro definition(Matcher definition, int offset, boolean active) {
        if (!definition.matches()) return null;
        String name = definition.group(1), parameters = definition.group(2);
        String replacement = definition.group(3);
        List<String> names = null;
        StringBuilder body = new StringBuilder();
        if (active && parameters != null && parameters.length() + replacement.length() <= MAX_MACRO_BODY) {
            names = new ArrayList<>();
            for (String parameter : parameters.split(",", -1)) {
                String clean = parameter.trim();
                if (!IDENTIFIER.matcher(clean).matches() || names.contains(clean)) { names = null; break; }
                names.add(clean);
            }
            if (names != null) {
                for (Token token : tokenize(replacement, null)) body.append(token.text);
            }
        }
        return new Macro(name, offset, names, body.toString());
    }

    private String owner(int[] argument, int call) {
        String direct = findClass(argument);
        if (direct != null) return direct;
        if (argument[1] != argument[0] + 1) return null;
        String name = tokens.get(argument[0]).text;
        if (!IDENTIFIER.matcher(name).matches()) return null;
        int scope = tokens.get(call).scope;
        // Restrict aliases to the enclosing function, including assignments before nested blocks.
        for (int outer = scope; outer >= 0; outer = tokens.get(outer).scope) {
            if (at(outer - 1, ")")) {
                int head = tokens.get(outer - 1).mate - 1;
                if (head >= 0 && !at(head, "if") && !at(head, "for") && !at(head, "while")
                        && !at(head, "switch") && !at(head, "catch")) { scope = outer; break; }
            }
        }
        if (scope < 0) return null;
        int assignment = -1;
        for (int i = scope + 1; i < call; i++) {
            if (!at(i, name)) continue;
            if (at(i - 1, "jclass") || at(i - 1, "auto")) {
                if (assignment >= 0 && visible(i, call)) return null;
            }
            if (!at(i + 1, "=") || at(i + 2, "=")) continue;
            if (assignment >= 0 || !visible(i, call)
                    || at(i - 1, ".") || at(i - 1, "->") || at(i - 1, "::")) return null;
            if (!at(i - 1, "jclass") && !at(i - 1, "auto")) return null;
            if (!at(i - 2, ";") && !at(i - 2, "{") && !at(i - 2, "}") && !at(i - 2, "const")) return null;
            assignment = i;
        }
        if (assignment < 0) return null;
        int end = assignment + 2;
        while (end < call && !at(end, ";") && !at(end, ",")) {
            int mate = tokens.get(end).mate;
            end = mate > end ? mate + 1 : end + 1;
        }
        return findClass(new int[] {assignment + 2, end});
    }

    private String findClass(int[] expression) {
        for (int i = expression[0] + 2; i <= expression[0] + 5 && i < expression[1] - 1; i++) {
            if (!at(i, "FindClass") || receiverStart(i) != expression[0] || !at(i + 1, "(")) continue;
            if (tokens.get(i + 1).mate != expression[1] - 1) return null;
            List<int[]> args = jniArguments(i, 1);
            if (args.isEmpty()) return null;
            String name = literal(args.get(0));
            return name != null && CLASS.matcher(name).matches() ? name : null;
        }
        return null;
    }

    private List<int[]> jniArguments(int method, int count) {
        int receiver = receiverStart(method);
        if (receiver < 0 || !at(method + 1, "(")) return Collections.emptyList();
        List<int[]> arguments = fields(method + 1);
        if (receiver == method - 2 && arguments.size() == count) return arguments;
        if (receiver == method - 5 && arguments.size() == count + 1
                && at(arguments.get(0)[0], tokens.get(receiver + 2).text)
                && arguments.get(0)[1] == arguments.get(0)[0] + 1)
            return arguments.subList(1, arguments.size());
        return Collections.emptyList();
    }

    private int receiverStart(int method) {
        if (at(method - 1, "->") && identifier(method - 2)) return method - 2;
        if ((at(method - 1, "->") || at(method - 1, ".")) && at(method - 2, ")")
                && identifier(method - 3) && at(method - 4, "*") && at(method - 5, "("))
            return method - 5;
        return -1;
    }

    private boolean identifier(int index) {
        return index >= 0 && IDENTIFIER.matcher(tokens.get(index).text).matches();
    }

    private boolean visible(int declaration, int usage) {
        int scope = tokens.get(declaration).scope;
        for (int outer = tokens.get(usage).scope; outer >= 0; outer = tokens.get(outer).scope) {
            if (outer == scope) return true;
        }
        return scope < 0;
    }

    private static IdeSymbolOutline.Symbol function(String pointer, List<IdeSymbolOutline.Symbol> symbols) {
        boolean global = pointer.startsWith("::");
        String target = global ? pointer.substring(2) : pointer;
        boolean qualified = global || target.contains("::");
        IdeSymbolOutline.Symbol found = null;
        String declared = null;
        for (IdeSymbolOutline.Symbol symbol : symbols) {
            String name = symbol.key("::");
            if (!(qualified ? name.equals(target) : symbol.name.equals(target))) continue;
            if ("function".equals(symbol.kind)) {
                if (found != null) return null;
                found = symbol;
            } else if ("prototype".equals(symbol.kind)) {
                if (declared != null && !declared.equals(name)) return null;
                declared = name;
            }
        }
        return found != null && (declared == null || declared.equals(found.key("::"))) ? found : null;
    }

    private static boolean namesFunction(String pointer, IdeSymbolOutline.Symbol symbol) {
        String qualified = symbol.key("::");
        return pointer.startsWith("::") ? pointer.equals("::" + qualified)
            : pointer.equals(qualified) || qualified.endsWith("::" + pointer);
    }

    private static int count(Call call, Table table) {
        String expression = call.count, name = call.tableName;
        String sizeof = "sizeof(" + name + ")";
        if (expression.equals("std::size(" + name + ")") || expression.equals(sizeof + "/sizeof(" + name + "[0])")
                || expression.equals(sizeof + "/sizeof(JNINativeMethod)")) return table.rows.size();
        int value = integer(expression);
        return value >= 0 && value <= table.rows.size() ? value : 0;
    }

    static int integer(String expression) {
        if (!INTEGER.matcher(expression).matches()) return -1;
        try { return Integer.decode(expression); }
        catch (NumberFormatException ignored) { return -1; }
    }

    private List<int[]> fields(int open) {
        return fields(tokens, open);
    }

    static List<int[]> fields(List<Token> tokens, int open) {
        int close = tokens.get(open).mate;
        if (close < 0) return Collections.emptyList();
        List<int[]> result = new ArrayList<>();
        int start = open + 1;
        for (int i = start; i < close; i++) {
            if (tokens.get(i).text.equals(",")) {
                if (start == i) return Collections.emptyList();
                result.add(new int[] {start, i});
                start = i + 1;
            }
            else if (tokens.get(i).mate > i) i = tokens.get(i).mate;
        }
        if (start < close) result.add(new int[] {start, close});
        return result;
    }

    private String compact(int[] range) {
        return compact(tokens, range);
    }

    private static String compact(List<Token> tokens, int[] range) {
        StringBuilder value = new StringBuilder();
        for (int i = range[0]; i < range[1]; i++) value.append(tokens.get(i).text);
        return value.toString();
    }

    private String literal(int[] range) {
        if (range[1] != range[0] + 1) return null;
        String value = tokens.get(range[0]).text;
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"") && !value.contains("\\")
            ? value.substring(1, value.length() - 1) : null;
    }

    private boolean at(int index, String text) { return index >= 0 && index < tokens.size() && tokens.get(index).text.equals(text); }
    private static List<Token> tokenize(String source, IdeJniRegistrations parser) {
        return tokenize(source, parser, parser != null);
    }

    private static List<Token> tokenize(String source, IdeJniRegistrations parser, boolean skipDirectives) {
        List<Token> tokens = new ArrayList<>();
        Deque<Integer> pairs = new ArrayDeque<>(), scopes = new ArrayDeque<>();
        for (int i = 0; i < source.length();) {
            if (tokens.size() == MAX_TOKENS || Thread.currentThread().isInterrupted()) return Collections.emptyList();
            char c = source.charAt(i);
            if (Character.isWhitespace(c)) { i++; continue; }
            if (c == '#' && skipDirectives) {
                int start = i;
                i = directiveEnd(source, i);
                if (parser != null) parser.directive(source.substring(start, i), start);
                continue;
            }
            int end = rawEnd(source, i);
            if (end == i) end = IdeSyntaxTokens.literalEnd(source, i, false, false);
            if (c == '/' && end > i) { i = end; continue; }
            if (end == i) {
                end = i + 1;
                if (Character.isJavaIdentifierPart(c)) {
                    while (end < source.length() && Character.isJavaIdentifierPart(source.charAt(end))) end++;
                } else if (source.startsWith("->", i) || source.startsWith("::", i)) end++;
            }
            Token token = new Token(source.substring(i, end), i, scopes.isEmpty() ? -1 : scopes.peek(),
                parser != null && parser.conditionalDepth > 0);
            if (end == i + 1 && "([{".indexOf(c) >= 0) {
                pairs.push(tokens.size());
                if (c == '{') scopes.push(tokens.size());
            } else if (end == i + 1 && ")]}".indexOf(c) >= 0 && !pairs.isEmpty()) {
                char expected = "([{".charAt(")]}".indexOf(c));
                if (tokens.get(pairs.peek()).text.charAt(0) == expected) {
                    token.mate = pairs.pop();
                    tokens.get(token.mate).mate = tokens.size();
                    if (c == '}') scopes.pop();
                }
            }
            tokens.add(token);
            i = end;
        }
        return tokens;
    }

    private static int directiveEnd(String source, int start) {
        int end = start;
        while (end < source.length()) {
            char next = source.charAt(end++);
            if (next != '\n' && next != '\r') continue;
            int previous = end - 2;
            if (next == '\r' && end < source.length() && source.charAt(end) == '\n') end++;
            if (previous < start || source.charAt(previous) != '\\') break;
        }
        return end;
    }

    private static String joinLines(String text) {
        return text.replaceAll("\\\\\\r?\\n|\\\\\\r", "");
    }

    private static int rawEnd(String source, int start) {
        int quote = start;
        if (source.startsWith("u8R\"", start)) quote += 2;
        else if (source.startsWith("uR\"", start) || source.startsWith("UR\"", start)
                || source.startsWith("LR\"", start)) quote++;
        if (!source.startsWith("R\"", quote)) return start;
        int open = source.indexOf('(', quote + 2);
        if (open < 0 || open - quote > 18) return start;
        String delimiter = source.substring(quote + 2, open);
        int close = source.indexOf(")" + delimiter + '"', open + 1);
        return close < 0 ? source.length() : close + delimiter.length() + 2;
    }
}
