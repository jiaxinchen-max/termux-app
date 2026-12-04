package com.termux.ui.ide;

import com.termux.ui.ide.IdeJniRegistrations.Row;
import com.termux.ui.ide.IdeJniRegistrations.Token;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Bounded source analysis of a local JNI table between its declaration and registration. */
final class IdeJniTableFlow {
    private static final int MAX_PATHS = 8, MAX_STEPS = 512, MAX_DEPTH = 8;
    private static final List<String> INTEGERS = Arrays.asList("int", "jint");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][\\w$]*");

    interface Rows { Row read(int start, int end); }

    static final class State {
        final List<Row> rows;
        final Map<String, Integer> values = new LinkedHashMap<>();
        final Map<String, Boolean> conditions = new LinkedHashMap<>();

        State(List<Row> rows) { this.rows = new ArrayList<>(rows); }

        State copy() {
            State copy = new State(rows);
            copy.values.putAll(values);
            copy.conditions.putAll(conditions);
            return copy;
        }
    }

    static final class Helper {
        final IdeJniTableFlow flow;
        final int begin, end, tableParameter;
        final List<String> parameters;

        Helper(IdeJniTableFlow flow, int begin, int end, int tableParameter, List<String> parameters) {
            this.flow = flow; this.begin = begin; this.end = end;
            this.tableParameter = tableParameter; this.parameters = parameters;
        }
    }

    private static final class Unknown extends Exception {
        Unknown() { super(null, null, false, false); }
    }

    private static final class Budget {
        int steps;

        void step(int depth) throws Unknown {
            if (++steps > MAX_STEPS || depth > MAX_DEPTH || Thread.currentThread().isInterrupted()) throw new Unknown();
        }
    }

    private final List<Token> tokens;
    private final Rows rowReader;
    private final Map<Integer, Helper> resolved;
    private final Map<Integer, String> unresolved;

    IdeJniTableFlow(List<Token> tokens, Rows rowReader, Map<Integer, Helper> resolved, Map<Integer, String> unresolved) {
        this.tokens = tokens; this.rowReader = rowReader; this.resolved = resolved; this.unresolved = unresolved;
    }

    List<State> evaluate(int start, int end, String table, List<Row> rows) {
        try {
            return run(start, end, table, new State(rows), new Budget(), 0);
        } catch (Unknown unknown) {
            return Collections.emptyList();
        }
    }

    static Integer integerExpression(List<Token> tokens, State state) {
        try { return new Expression(tokens, 0, tokens.size(), state).value(); }
        catch (Unknown unknown) { return null; }
    }

    private List<State> run(int start, int end, String table, State initial, Budget budget, int depth) throws Unknown {
        List<State> paths = Collections.singletonList(initial);
        for (int cursor = start; cursor < end;) {
            budget.step(depth);
            int next = statementEnd(cursor, end, depth);
            List<State> updated = new ArrayList<>();
            for (State state : paths) {
                if (at(cursor, "if")) branch(cursor, next, table, state, budget, depth, updated);
                else if (at(cursor, "for")) updated.addAll(loop(cursor, next, table, state, budget, depth));
                else if (at(cursor, "{")) updated.addAll(block(cursor, next, table, state, budget, depth));
                else updated.addAll(statement(cursor, next - 1, table, state, budget, depth));
                if (updated.size() > MAX_PATHS) throw new Unknown();
            }
            paths = updated;
            cursor = next;
        }
        return paths;
    }

    private int statementEnd(int start, int end, int depth) throws Unknown {
        if (start >= end || depth > MAX_DEPTH) throw new Unknown();
        if (at(start, "{")) return matched(start, end) + 1;
        if (at(start, "for") && at(start + 1, "("))
            return statementEnd(matched(start + 1, end) + 1, end, depth + 1);
        if (at(start, "if") && at(start + 1, "(")) {
            int next = statementEnd(matched(start + 1, end) + 1, end, depth + 1);
            return at(next, "else") ? statementEnd(next + 1, end, depth + 1) : next;
        }
        for (int i = start; i < end; i++) {
            if (at(i, ";")) return i + 1;
            if (at(i, "(") || at(i, "[") || at(i, "{")) i = matched(i, end);
        }
        throw new Unknown();
    }

    private List<State> loop(int start, int end, String table, State initial, Budget budget, int depth) throws Unknown {
        int close = matched(start + 1, end);
        int initEnd = statementEnd(start + 2, close, depth) - 1;
        int testEnd = statementEnd(initEnd + 1, close, depth) - 1;
        List<String> original = new ArrayList<>(initial.values.keySet());
        if (start + 2 < initEnd) scalar(start + 2, initEnd, table, initial);
        List<State> active = Collections.singletonList(initial);
        List<State> done = new ArrayList<>();
        while (!active.isEmpty()) {
            List<State> next = new ArrayList<>();
            for (State state : active) {
                budget.step(depth);
                Integer condition = new Expression(tokens, initEnd + 1, testEnd, state).value();
                if (condition == null) throw new Unknown();
                if (condition == 0) {
                    state.values.keySet().retainAll(original);
                    done.add(state);
                } else {
                    for (State iteration : block(close + 1, end, table, state, budget, depth)) {
                        if (testEnd + 1 < close) scalar(testEnd + 1, close, table, iteration);
                        next.add(iteration);
                    }
                }
                if (done.size() + next.size() > MAX_PATHS) throw new Unknown();
            }
            active = next;
        }
        return done;
    }

    private void branch(int start, int end, String table, State state, Budget budget, int depth,
                        List<State> results) throws Unknown {
        int close = matched(start + 1, end), thenStart = close + 1;
        int thenEnd = statementEnd(thenStart, end, depth + 1);
        for (int i = start + 2; i < close; i++) if (at(i, table)) throw new Unknown();
        String flag = close == start + 3 && identifier(start + 2) ? token(start + 2) : null;
        Integer value = new Expression(tokens, start + 2, close, state).value();
        Boolean decision = value == null ? state.conditions.get(flag) : Boolean.valueOf(value != 0);
        if (decision == null || decision) {
            State yes = decision == null ? state.copy() : state;
            if (flag != null && decision == null) yes.conditions.put(flag, true);
            results.addAll(block(thenStart, thenEnd, table, yes, budget, depth));
        }
        if (decision == null || !decision) {
            if (flag != null && decision == null) state.conditions.put(flag, false);
            if (at(thenEnd, "else")) results.addAll(block(thenEnd + 1, end, table, state, budget, depth));
            else results.add(state);
        }
    }

    private List<State> block(int start, int end, String table, State state, Budget budget, int depth) throws Unknown {
        List<String> original = new ArrayList<>(state.values.keySet());
        List<State> results = at(start, "{") ? run(start + 1, end - 1, table, state, budget, depth + 1)
            : run(start, end, table, state, budget, depth + 1);
        for (State result : results) result.values.keySet().retainAll(original);
        return results;
    }

    private List<State> statement(int start, int end, String table, State state, Budget budget, int depth) throws Unknown {
        if (start == end) return Collections.singletonList(state);
        if (at(start, table) && at(start + 1, "[")) {
            int close = matched(start + 1, end);
            if (!at(close + 1, "=")) throw new Unknown();
            Integer slot = index(start + 2, close, state);
            if (slot == null || slot < 0 || slot >= state.rows.size()) throw new Unknown();
            Row row = rowReader.read(close + 2, end);
            if (row == null) throw new Unknown();
            state.rows.set(slot, row);
        } else if (identifier(start) && at(start + 1, "(")) {
            return call(start, end, table, state, budget, depth);
        } else {
            scalar(start, end, table, state);
        }
        return Collections.singletonList(state);
    }

    private void scalar(int start, int end, String table, State state) throws Unknown {
        if (end == start + 3 && (at(start, "+") || at(start, "-")) && at(start + 1, token(start))) {
            if (index(start, end, state) == null) throw new Unknown();
            return;
        }
        boolean declaration = INTEGERS.contains(token(start));
        int variable = declaration ? start + 1 : start;
        String name = token(variable);
        if (!identifier(variable) || name.equals(table)) throw new Unknown();
        if (declaration == state.values.containsKey(name)) throw new Unknown();
        if (at(variable + 1, "=") && variable + 2 < end) {
            for (int i = variable + 2; i < end; i++) if (at(i, table)) throw new Unknown();
            Integer value = new Expression(tokens, variable + 2, end, state).value();
            state.values.put(name, value);
            state.conditions.remove(name);
        } else if (declaration && variable + 1 == end) {
            state.values.put(name, null);
            state.conditions.remove(name);
        } else if (!declaration && variable + 3 == end && (at(variable + 1, "+") || at(variable + 1, "-"))
                && at(variable + 2, token(variable + 1))) {
            index(variable, end, state);
        } else throw new Unknown();
    }

    private Integer index(int start, int end, State state) throws Unknown {
        if (end == start + 3) {
            boolean prefix = at(start, "+") || at(start, "-");
            int variable = prefix ? start + 2 : start;
            int sign = prefix ? start : start + 1;
            if (identifier(variable) && (at(sign, "+") || at(sign, "-")) && at(sign + 1, token(sign))) {
                String name = token(variable);
                Integer before = state.values.get(name);
                if (before == null) throw new Unknown();
                int after = bounded((long) before + (at(sign, "+") ? 1 : -1));
                state.values.put(name, after);
                state.conditions.remove(name);
                return prefix ? after : before;
            }
        }
        return new Expression(tokens, start, end, state).value();
    }

    private List<State> call(int start, int end, String table, State state, Budget budget, int depth) throws Unknown {
        if (matched(start + 1, end) != end - 1) throw new Unknown();
        List<int[]> arguments = IdeJniRegistrations.fields(tokens, start + 1);
        int position = -1;
        for (int i = 0; i < arguments.size(); i++) {
            int[] arg = arguments.get(i);
            if (arg[1] == arg[0] + 1 && at(arg[0], table)) {
                if (position >= 0) throw new Unknown();
                position = i;
            }
        }
        if (position < 0) throw new Unknown();
        int offset = tokens.get(start).offset;
        String name = token(start);
        Helper helper = resolved.get(offset);
        if (helper == null) helper = localHelper(name, position, arguments.size());
        if (helper == null) {
            unresolved.put(offset, name);
            throw new Unknown();
        }
        if (helper.tableParameter != position || helper.parameters.size() != arguments.size()) throw new Unknown();
        State input = new State(state.rows);
        for (int i = 0; i < arguments.size(); i++) {
            if (i == position) continue;
            int[] range = arguments.get(i);
            for (int j = range[0]; j < range[1]; j++) if (at(j, table)) throw new Unknown();
            input.values.put(helper.parameters.get(i), new Expression(tokens, range[0], range[1], state).value());
        }
        List<State> results = new ArrayList<>();
        for (State output : helper.flow.run(helper.begin, helper.end, helper.parameters.get(position), input, budget, depth + 1)) {
            State nested = state.copy();
            for (int i = 0; i < output.rows.size(); i++) nested.rows.set(i, output.rows.get(i));
            results.add(nested);
        }
        return results;
    }

    private Helper localHelper(String name, int position, int arity) {
        Helper selected = null;
        for (int i = 1; i < tokens.size(); i++) {
            if (tokens.get(i).scope >= 0 || !at(i, name) || !at(i - 1, "void") || !at(i + 1, "(")) continue;
            Helper candidate = helperAt(i);
            if (candidate == null) {
                int close = tokens.get(i + 1).mate;
                if (close >= 0 && !at(close + 1, ";")) return null;
                continue;
            }
            if (selected != null || candidate.tableParameter != position || candidate.parameters.size() != arity) return null;
            selected = candidate;
        }
        return selected;
    }

    Helper helperAtOffset(int offset, String name) {
        for (int i = 0; i < tokens.size(); i++)
            if (tokens.get(i).offset == offset && at(i, name)) return helperAt(i);
        return null;
    }

    private Helper helperAt(int name) {
        if (!at(name - 1, "void") || !at(name + 1, "(") || tokens.get(name).conditional) return null;
        int close = tokens.get(name + 1).mate;
        if (close < 0 || !at(close + 1, "{")) return null;
        int body = close + 1, end = tokens.get(body).mate, table = -1;
        if (end <= body) return null;
        List<String> parameters = new ArrayList<>();
        for (int[] arg : IdeJniRegistrations.fields(tokens, name + 1)) {
            int from = arg[0], to = arg[1], variable = to - 1;
            if (at(from, "JNINativeMethod") && (at(from + 1, "*") && to == from + 3
                    || to == from + 4 && at(to - 2, "[") && at(to - 1, "]"))) {
                if (table >= 0) return null;
                table = parameters.size();
                if (at(to - 1, "]")) variable = to - 3;
            } else if (!INTEGERS.contains(token(from)) || to != from + 2) return null;
            if (!identifier(variable) || parameters.contains(token(variable))) return null;
            parameters.add(token(variable));
        }
        for (int i = body + 1; i < end; i++) if (tokens.get(i).conditional) return null;
        if (at(end - 2, "return") && at(end - 1, ";")) end -= 2;
        return table < 0 ? null : new Helper(this, body + 1, end, table, parameters);
    }

    private int matched(int open, int end) throws Unknown {
        int close = tokens.get(open).mate;
        if (close <= open || close >= end) throw new Unknown();
        return close;
    }

    private String token(int index) { return index >= 0 && index < tokens.size() ? tokens.get(index).text : ""; }
    private boolean at(int index, String expected) { return token(index).equals(expected); }
    private boolean identifier(int index) { return IDENTIFIER.matcher(token(index)).matches(); }

    private static int bounded(long value) throws Unknown {
        if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) throw new Unknown();
        return (int) value;
    }

    private static final class Expression {
        private final List<Token> tokens;
        private final int end;
        private final State state;
        private int cursor;

        Expression(List<Token> tokens, int start, int end, State state) {
            this.tokens = tokens; this.cursor = start; this.end = end; this.state = state;
        }

        Integer value() throws Unknown {
            if (end - cursor > 48) throw new Unknown();
            Integer result = comparison();
            if (cursor != end) throw new Unknown();
            return result;
        }

        private Integer comparison() throws Unknown {
            Integer left = sum();
            String operation = current();
            if (operation.length() != 1 || "=!<>".indexOf(operation.charAt(0)) < 0) return left;
            cursor++;
            if ("=".equals(current())) { operation += "="; cursor++; }
            else if (operation.equals("=") || operation.equals("!")) throw new Unknown();
            Integer right = sum();
            if (left == null || right == null) return null;
            int order = Integer.compare(left, right);
            switch (operation) {
                case "==": return order == 0 ? 1 : 0;
                case "!=": return order != 0 ? 1 : 0;
                case "<": return order < 0 ? 1 : 0;
                case "<=": return order <= 0 ? 1 : 0;
                case ">": return order > 0 ? 1 : 0;
                default: return order >= 0 ? 1 : 0;
            }
        }

        private Integer sum() throws Unknown {
            Integer value = atom();
            while (current().equals("+") || current().equals("-")) {
                boolean add = current().equals("+");
                cursor++;
                Integer next = atom();
                value = value == null || next == null ? null : bounded(add ? (long) value + next : (long) value - next);
            }
            return value;
        }

        private Integer atom() throws Unknown {
            if (cursor >= end) throw new Unknown();
            String token = tokens.get(cursor++).text;
            if (token.equals("(")) {
                Integer value = comparison();
                if (!current().equals(")")) throw new Unknown();
                cursor++;
                return value;
            }
            if (token.equals("+")) return atom();
            if (token.equals("!") || token.equals("-")) {
                Integer value = atom();
                if (value == null) return null;
                return token.equals("!") ? (value == 0 ? 1 : 0) : bounded(-(long) value);
            }
            if (token.equals("true") || token.equals("false")) return token.equals("true") ? 1 : 0;
            int number = IdeJniRegistrations.integer(token);
            if (number >= 0) return number;
            if (IDENTIFIER.matcher(token).matches()) return state.values.get(token);
            throw new Unknown();
        }

        private String current() { return cursor < end ? tokens.get(cursor).text : ""; }
    }
}
