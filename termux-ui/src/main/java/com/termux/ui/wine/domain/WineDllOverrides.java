package com.termux.ui.wine.domain;

import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Per-game DLL names and load orders stored as a single launch environment value. */
public final class WineDllOverrides {
    public static final String KEY = "GAMES_CUSTOM_DLL_OVERRIDES";
    public static final String INVALID = "custom_dll_overrides_invalid";
    public static final String UNSUPPORTED = "custom_dll_hangover_load_order_unsupported";

    // Leave room for base64 expansion under LaunchSpecCodec's per-line limit.
    private static final int MAX_ENCODED_LENGTH = 32 * 1024;
    private static final Pattern MODULE = Pattern.compile("[a-z0-9_](?:[a-z0-9_.-]*[a-z0-9_-])?");
    private static final Set<String> CONTROLLER_DLLS = new HashSet<>(Arrays.asList(
        "dinput", "dinput8", "xinput1_1", "xinput1_2", "xinput1_3", "xinput1_4", "xinput9_1_0", "xinputuap"));

    public enum Order {
        BUILTIN("builtin"), NATIVE("native"), NATIVE_BUILTIN("native,builtin");

        private final String value;

        Order(String value) { this.value = value; }

        private static Order parse(String value) {
            for (Order order : values()) {
                if (order.value.equals(value)) return order;
            }
            throw new IllegalArgumentException(INVALID);
        }
    }

    private WineDllOverrides() {}

    public static String normalizeName(String input) {
        String name = input.trim().toLowerCase(Locale.ROOT);
        if (name.endsWith(".dll")) name = name.substring(0, name.length() - 4);
        requireModule(name);
        return name;
    }

    public static String displayName(String module) {
        return module.toUpperCase(Locale.ROOT);
    }

    public static boolean isAllowed(String module, Order order, boolean hangover) {
        return !hangover || order != Order.NATIVE || !CONTROLLER_DLLS.contains(module);
    }

    public static Map<String, Order> parse(String value) {
        Map<String, Order> result = new LinkedHashMap<>();
        if (value == null || value.isEmpty()) return result;
        if (value.length() > MAX_ENCODED_LENGTH) throw new IllegalArgumentException(INVALID);
        for (String entry : value.split(";", -1)) {
            int separator = entry.indexOf('=');
            if (separator < 0) throw new IllegalArgumentException(INVALID);
            String module = entry.substring(0, separator);
            requireModule(module);
            Order order = Order.parse(entry.substring(separator + 1));
            if (result.put(module, order) != null) throw new IllegalArgumentException(INVALID);
        }
        return result;
    }

    public static String encode(Map<String, Order> overrides) {
        StringBuilder value = new StringBuilder();
        for (Map.Entry<String, Order> entry : overrides.entrySet()) {
            requireModule(entry.getKey());
            if (value.length() > 0) value.append(';');
            value.append(entry.getKey()).append('=').append(entry.getValue().value);
            if (value.length() > MAX_ENCODED_LENGTH) throw new IllegalArgumentException(INVALID);
        }
        return value.toString();
    }

    public static void validate(String value, boolean hangover) {
        for (Map.Entry<String, Order> entry : parse(value).entrySet()) {
            if (!isAllowed(entry.getKey(), entry.getValue(), hangover))
                throw new IllegalArgumentException(UNSUPPORTED);
        }
    }

    private static void requireModule(String module) {
        if (!MODULE.matcher(module).matches() || module.endsWith(".dll"))
            throw new IllegalArgumentException(INVALID);
    }
}
