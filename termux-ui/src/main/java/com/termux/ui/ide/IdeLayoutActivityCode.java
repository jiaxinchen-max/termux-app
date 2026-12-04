package com.termux.ui.ide;

import java.util.HashMap;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Lightweight recognition of explicit source expressions, without loading or executing project code. */
final class IdeLayoutActivityCode {
    private static final String NAME = "[A-Za-z_$][A-Za-z0-9_$]{0,127}";
    private static final String QUALIFIED = NAME + "(?:\\." + NAME + "){0,31}";
    private static final String RECEIVER = "(?<![\\w.$])(?:(?:this|super)\\.)?";
    private static final String ROOT = "\\.(?:root|getRoot\\s*\\(\\s*\\))";
    private static final Pattern PACKAGE = Pattern.compile("(?m)^[\\t ]*package\\s+(" + QUALIFIED + ")");
    private static final Pattern CLASS = Pattern.compile("\\bclass\\s+(" + NAME + ")");
    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s+(" + QUALIFIED + ")(?:[\\t ]+as[\\t ]+(" + NAME + "))?");
    private static final Pattern CONTENT = Pattern.compile(RECEIVER + "setContentView\\s*\\(");
    private static final Pattern LAYOUT = Pattern.compile("(?:(" + QUALIFIED + ")\\.)?R\\.layout\\.([a-z_][a-z0-9_]*)");
    private static final Pattern THEME = Pattern.compile(RECEIVER + "setTheme\\s*\\(");
    private static final Pattern STYLE = Pattern.compile("(?:(" + QUALIFIED + ")\\.)?R\\.style\\.(" + NAME + ")");
    private static final String STYLE_EXPRESSION = "(?:" + QUALIFIED + "\\.)?R\\.style\\." + NAME;
    private static final Pattern TERNARY_STYLES = Pattern.compile("(?s).+\\?\\s*(" + STYLE_EXPRESSION + ")\\s*:\\s*(" + STYLE_EXPRESSION + ")");
    private static final Pattern IF_STYLES = Pattern.compile("\\s*(" + STYLE_EXPRESSION + ")\\s+else\\s+(" + STYLE_EXPRESSION + ")");
    private static final Pattern IF_PREFIX = Pattern.compile("if\\s*\\(");
    private static final Pattern ON_CREATE = Pattern.compile("(?<![\\w.$])onCreate\\s*\\([^{};]*\\)\\s*\\{");
    private static final Pattern CONTROL = Pattern.compile("\\b(?:if|else|when|switch|for|while|do|try|catch|return|throw)\\b|->|&&|\\|\\||\\?");
    private static final Pattern BINDING_INFLATE = Pattern.compile("(" + QUALIFIED + ")\\.inflate\\s*\\(");
    private static final Pattern BINDING_ROOT = Pattern.compile("(?:this\\.)?(" + NAME + ")" + ROOT);
    private static final Pattern ROOT_SUFFIX = Pattern.compile("\\s*" + ROOT + "\\s*");

    static final class Themes {
        static final Themes MANIFEST = new Themes("", Collections.emptySet());
        final String automatic;
        final Set<String> choices;

        private Themes(String automatic, Set<String> choices) {
            this.automatic = automatic;
            this.choices = Collections.unmodifiableSet(new LinkedHashSet<>(choices));
        }
    }

    /** Null means the source did not attach this layout. Conditions are represented as selectable outcomes. */
    static Themes matchedThemes(String source, boolean kotlin, String className, String packageName,
                                String namespace, Set<String> layouts) {
        return matchedThemes(source, kotlin, className, packageName, namespace, layouts,
            (layout, theme) -> layouts.contains(layout));
    }

    static Themes matchedThemes(String source, boolean kotlin, String className, String packageName,
                                String namespace, Set<String> layouts, BiPredicate<String, Themes> references) {
        if (!kotlin && source.contains("\\u") || kotlin && source.contains("$" + "{")) return null;
        String code = normalizeDots(IdeSyntaxTokens.withoutLiterals(source, kotlin));
        Matcher declaredPackage = PACKAGE.matcher(code);
        if (!declaredPackage.find() || !packageName.equals(declaredPackage.group(1))) return null;
        Matcher classes = CLASS.matcher(code);
        if (!classes.find() || !className.equals(classes.group(1))) return null;
        int body = code.indexOf('{', classes.end());
        if (body < 0) return null;
        int end = matchingEnd(code, body, '{', '}', code.length());
        if (end < 0 || classes.find() && classes.start() < end) return null;

        Map<String, String> imports = new HashMap<>();
        Matcher imported = IMPORT.matcher(code).region(0, body);
        while (imported.find()) {
            String path = imported.group(1);
            imports.put(imported.group(2) == null ? path.substring(path.lastIndexOf('.') + 1) : imported.group(2), path);
        }
        String resourceOwner = imports.getOrDefault("R", packageName + ".R");
        Map<String, String> bindings = bindingTypes(layouts);
        Set<String> themes = new LinkedHashSet<>(), choices = new LinkedHashSet<>();
        Matcher calls = CONTENT.matcher(code).region(body + 1, end);
        for (int limit = 0; calls.find(); limit++) {
            if (limit == 32) return null;
            int close = matchingEnd(code, calls.end() - 1, '(', ')', end);
            if (close < 0) return null;
            String argument = code.substring(calls.end(), close).trim();
            int inflatedAt = calls.start();
            String reference;
            Matcher layout = LAYOUT.matcher(argument);
            if (layout.matches()) {
                String owner = owner(layout.group(1), resourceOwner);
                reference = IdeLayoutTheme.qualify(owner, "@layout/" + layout.group(2));
            } else {
                BindingInflation inflation = inflatedBinding(argument, packageName, imports, bindings);
                if (inflation == null || !ROOT_SUFFIX.matcher(argument.substring(inflation.end + 1)).matches()) {
                    Matcher binding = BINDING_ROOT.matcher(argument);
                    if (!binding.matches()) continue;
                    int block = enclosingBlock(code, body, calls.start());
                    inflation = assignedBinding(code, block + 1, calls.start(), binding.group(1), packageName, imports, bindings);
                    if (inflation == null) continue;
                    inflatedAt = inflation.start;
                }
                reference = inflation.layout;
            }
            Themes result = runtimeThemes(code, body, end, inflatedAt, calls.start(), namespace, resourceOwner);
            if (!references.test(reference, result)) continue;
            themes.add(result.automatic);
            choices.addAll(result.choices);
        }
        if (themes.isEmpty()) return null;
        if (themes.size() > 1) choices.addAll(themes);
        choices.remove("");
        return new Themes(themes.size() == 1 ? themes.iterator().next() : "", choices);
    }

    private static Themes runtimeThemes(String code, int body, int end, int inflatedAt, int contentAt,
                                        String namespace, String resourceOwner) {
        Matcher creates = ON_CREATE.matcher(code).region(body + 1, end);
        while (creates.find() && creates.end() <= inflatedAt) {
            if (enclosingBlock(code, body, creates.start()) != body) continue;
            int start = creates.end() - 1;
            int close = matchingEnd(code, start, '{', '}', end);
            if (close < contentAt) continue;
            Matcher setter = THEME.matcher(code).region(start + 1, close);
            Set<String> alternatives = new LinkedHashSet<>();
            String automatic = "";
            int calls = 0;
            while (setter.find() && setter.start() < inflatedAt) {
                if (++calls > 16) return Themes.MANIFEST;
                int argumentEnd = matchingEnd(code, setter.end() - 1, '(', ')', inflatedAt);
                if (argumentEnd < 0) return Themes.MANIFEST;
                String expression = code.substring(setter.end(), argumentEnd).trim();
                String direct = styleField(expression, namespace, resourceOwner);
                if (!direct.isEmpty()) {
                    alternatives.add(direct);
                    if (calls == 1 && enclosingBlock(code, start, setter.start()) == start
                            && !CONTROL.matcher(code).region(start + 1, setter.start()).find()) automatic = direct;
                } else conditionalStyles(expression, namespace, resourceOwner, alternatives);
            }
            return calls == 1 && !automatic.isEmpty()
                ? new Themes(automatic, Collections.emptySet())
                : new Themes("", alternatives);
        }
        return Themes.MANIFEST;
    }

    private static void conditionalStyles(String expression, String namespace, String resourceOwner, Set<String> output) {
        Matcher arms = TERNARY_STYLES.matcher(expression);
        Matcher prefix = IF_PREFIX.matcher(expression);
        if (prefix.lookingAt()) {
            int close = matchingEnd(expression, prefix.end() - 1, '(', ')', expression.length());
            if (close < 0) return;
            arms = IF_STYLES.matcher(expression.substring(close + 1));
        }
        if (!arms.matches()) return;
        for (int index = 1; index <= 2; index++) {
            String field = styleField(arms.group(index), namespace, resourceOwner);
            if (!field.isEmpty()) output.add(field);
        }
    }

    private static String styleField(String expression, String namespace, String resourceOwner) {
        Matcher style = STYLE.matcher(expression);
        return style.matches() && namespace.equals(owner(style.group(1), resourceOwner)) ? style.group(2) : "";
    }

    private static final class BindingInflation {
        final String layout;
        final int start, end;

        BindingInflation(String layout, int start, int end) {
            this.layout = layout;
            this.start = start;
            this.end = end;
        }
    }

    private static BindingInflation assignedBinding(String code, int start, int end, String name, String packageName,
                                                    Map<String, String> imports, Map<String, String> bindings) {
        Matcher assignments = Pattern.compile("(?<![\\w.$])(?:this\\.)?" + Pattern.quote(name)
            + "(?:\\s*:\\s*" + QUALIFIED + ")?\\s*=(?!=)\\s*").matcher(code).region(start, end);
        BindingInflation result = null;
        while (assignments.find()) {
            if (result != null || enclosingBlock(code, start - 1, assignments.start()) != start - 1) return null;
            String expression = code.substring(assignments.end(), end);
            BindingInflation inflation = inflatedBinding(expression, packageName, imports, bindings);
            if (inflation == null) return null;
            // Only the inflation result itself may be assigned to the receiver.
            int next = inflation.end + 1;
            while (next < expression.length() && (expression.charAt(next) == ' ' || expression.charAt(next) == '\t')) next++;
            if (next < expression.length() && ";\n\r".indexOf(expression.charAt(next)) < 0) return null;
            result = new BindingInflation(inflation.layout, assignments.start(), inflation.end);
        }
        return result;
    }

    private static BindingInflation inflatedBinding(String expression, String packageName, Map<String, String> imports,
                                                    Map<String, String> bindings) {
        Matcher factory = BINDING_INFLATE.matcher(expression);
        if (!factory.lookingAt()) return null;
        String type = factory.group(1);
        if (!type.contains(".")) type = imports.getOrDefault(type, packageName + "." + type);
        String layout = bindings.get(type);
        if (layout == null) return null;
        int end = matchingEnd(expression, factory.end() - 1, '(', ')', expression.length());
        return end < 0 ? null : new BindingInflation(layout, 0, end);
    }

    private static Map<String, String> bindingTypes(Set<String> layouts) {
        Map<String, String> types = new LinkedHashMap<>();
        for (String layout : layouts) {
            int colon = layout.indexOf(':');
            if (colon < 0) continue;
            StringBuilder type = new StringBuilder(layout.substring(1, colon)).append(".databinding.");
            String name = layout.substring(layout.indexOf('/') + 1);
            for (String piece : name.split("_")) {
                if (!piece.isEmpty()) type.append(Character.toUpperCase(piece.charAt(0))).append(piece.substring(1));
            }
            String key = type.append("Binding").toString();
            types.put(key, types.containsKey(key) ? null : layout);
        }
        types.values().removeIf(java.util.Objects::isNull);
        return types;
    }

    private static String owner(String qualifier, String resourceOwner) {
        if (qualifier != null) return qualifier;
        return resourceOwner.endsWith(".R") ? resourceOwner.substring(0, resourceOwner.length() - 2) : "";
    }

    private static int matchingEnd(String code, int start, char open, char close, int end) {
        int depth = 1;
        for (int index = start + 1; index < end; index++) {
            char token = code.charAt(index);
            if (token == open) depth++;
            else if (token == close && --depth == 0) return index;
        }
        return -1;
    }

    private static int enclosingBlock(String code, int start, int end) {
        int depth = 0;
        for (int index = end - 1; index >= start; index--) {
            char token = code.charAt(index);
            if (token == '}') depth++;
            else if (token == '{' && depth-- == 0) return index;
        }
        return start;
    }

    private static String normalizeDots(String code) {
        StringBuilder normalized = new StringBuilder(code.length());
        for (int i = 0; i < code.length(); ) {
            if (!Character.isWhitespace(code.charAt(i))) {
                normalized.append(code.charAt(i++));
                continue;
            }
            int start = i++;
            while (i < code.length() && Character.isWhitespace(code.charAt(i))) i++;
            if ((start == 0 || code.charAt(start - 1) != '.') && (i == code.length() || code.charAt(i) != '.'))
                normalized.append(code, start, i);
        }
        return normalized.toString();
    }

    private IdeLayoutActivityCode() {}
}
