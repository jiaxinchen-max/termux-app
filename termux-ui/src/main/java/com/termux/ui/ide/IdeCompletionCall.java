package com.termux.ui.ide;

import io.github.rosemoe.sora.lang.completion.snippet.CodeSnippet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;

/** Builds a call from parameter labels, without evaluating language-server snippet syntax. */
final class IdeCompletionCall {
    private static final int MAX_PARAMETERS = 255;
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{[1-9][0-9]{0,2}:([^\\{\\}\\r\\n]{1,240})\\}");
    private static final Pattern NATIVE_PARAMETER_NAME = Pattern.compile("[\\s*&]([\\p{L}_][\\p{L}\\p{N}_]*)$");
    private static final String IDENTIFIER = "[\\p{L}_][\\p{L}\\p{N}_]*";
    private static final List<String> UNKNOWN_ARGUMENTS = Collections.singletonList("");

    final List<String> typeArguments;
    final List<String> arguments;

    private IdeCompletionCall(List<String> typeArguments, List<String> arguments) {
        this.typeArguments = typeArguments;
        this.arguments = arguments;
    }

    static IdeCompletionCall javaMethod(String detail) {
        // javac formats executable types as <T>(java.util.Map<K,V>,int)R.
        int open = detail.indexOf('(');
        int close = detail.indexOf(')', open + 1);
        List<String> arguments = new ArrayList<>();
        if (open < 0 || close < 0) return new IdeCompletionCall(Collections.emptyList(), UNKNOWN_ARGUMENTS);
        if (close > open + 1) {
            int depth = 0;
            arguments.add("arg1");
            for (int i = open + 1; i < close; i++) {
                char ch = detail.charAt(i);
                if (ch == '<') depth++;
                if (ch == '>') depth--;
                if (ch == ',' && depth == 0 && arguments.size() < MAX_PARAMETERS)
                    arguments.add("arg" + (arguments.size() + 1));
            }
        }
        return new IdeCompletionCall(Collections.emptyList(), arguments);
    }

    static IdeCompletionCall clangd(String suffix) {
        int open = suffix.indexOf('(');
        int close = suffix.lastIndexOf(')');
        if (open < 0 || close < open || close != suffix.length() - 1 && !suffix.substring(close + 1).equals("$0"))
            return null;
        List<String> types = Collections.emptyList();
        if (open > 0) {
            if (suffix.charAt(0) != '<' || suffix.charAt(open - 1) != '>') return null;
            types = clangdSlots(suffix.substring(1, open - 1), "Type");
            if (types == null || types.isEmpty()) return null;
        }
        String parameters = suffix.substring(open + 1, close);
        List<String> arguments = parameters.equals("$0") ? UNKNOWN_ARGUMENTS : clangdSlots(parameters, "arg");
        return arguments == null ? null : new IdeCompletionCall(types, arguments);
    }

    private static List<String> clangdSlots(String text, String fallback) {
        List<String> slots = new ArrayList<>();
        if (text.isEmpty()) return slots;
        Matcher matcher = PLACEHOLDER.matcher(text);
        int position = 0;
        while (slots.size() < MAX_PARAMETERS && matcher.region(position, text.length()).lookingAt()) {
            String label = matcher.group(1);
            Matcher name = NATIVE_PARAMETER_NAME.matcher(label);
            slots.add(label.equals("...") || label.equals("…") ? ""
                : name.find() ? name.group(1) : fallback + (slots.size() + 1));
            position = matcher.end();
            if (position == text.length()) return slots;
            if (text.charAt(position++) != ',') break;
            while (position < text.length() && text.charAt(position) == ' ') position++;
        }
        return null;
    }

    static IdeCompletionCall nativeItem(JSONArray typeArguments, JSONArray arguments) {
        List<String> types = readSlots(typeArguments), values = readSlots(arguments);
        return types == null || values == null ? null : new IdeCompletionCall(types, values);
    }

    private static List<String> readSlots(JSONArray slots) {
        if (slots == null || slots.length() > MAX_PARAMETERS) return null;
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < slots.length(); i++) {
            Object value = slots.opt(i);
            if (!(value instanceof String)) return null;
            String label = (String) value;
            if (label.length() > 240 || !label.isEmpty() && !label.matches(IDENTIFIER)) return null;
            labels.add(label);
        }
        return labels;
    }

    int length() {
        return listLength(arguments) + (typeArguments.isEmpty() ? 0 : listLength(typeArguments));
    }

    private static int listLength(List<String> labels) {
        int length = 2 + 2 * Math.max(0, labels.size() - 1);
        for (String label : labels) length += label.length();
        return length;
    }

    CodeSnippet snippet() {
        CodeSnippet.Builder builder = new CodeSnippet.Builder();
        if (!typeArguments.isEmpty()) appendSlots(builder, typeArguments, '<', '>', 1);
        appendSlots(builder, arguments, '(', ')', 1 + typeArguments.size());
        return builder.addPlaceholder(0).build();
    }

    private static void appendSlots(CodeSnippet.Builder builder, List<String> labels, char open, char close, int first) {
        builder.addPlainText(String.valueOf(open));
        for (int i = 0; i < labels.size(); i++) {
            if (i != 0) builder.addPlainText(", ");
            builder.addPlaceholder(first + i, labels.get(i));
        }
        builder.addPlainText(String.valueOf(close));
    }
}
