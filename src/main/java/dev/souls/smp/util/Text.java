package dev.souls.smp.util;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

public final class Text {
    private static final Pattern TOKEN = Pattern.compile("%([a-zA-Z0-9_]+)%");
    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.builder()
            .character('&')
            .hexCharacter('#')
            .hexColors()
            .build();
    private static final LegacyComponentSerializer SECTION = LegacyComponentSerializer.builder()
            .character('\u00A7')
            .hexCharacter('#')
            .hexColors()
            .build();
    private static final Pattern SECTION_HEX = Pattern.compile("\u00A7#([0-9a-fA-F]{6})");

    private Text() {
    }

    public static String apply(String template, Object... pairs) {
        if (template == null) {
            return "";
        }
        if (pairs.length % 2 != 0) {
            throw new IllegalArgumentException("Placeholders must be key/value pairs");
        }
        Map<String, Object> values = new HashMap<>(pairs.length / 2);
        for (int i = 0; i < pairs.length; i += 2) {
            values.put(String.valueOf(pairs[i]), pairs[i + 1]);
        }
        return apply(template, values);
    }

    public static String apply(String template, Map<String, ?> values) {
        if (template == null) {
            return "";
        }
        Matcher matcher = TOKEN.matcher(template);
        StringBuilder out = new StringBuilder(template.length());
        while (matcher.find()) {
            Object value = values.get(matcher.group(1));
            String replacement = value == null ? matcher.group() : String.valueOf(value);
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    public static Component component(String legacy) {
        return AMPERSAND.deserialize(legacy == null ? "" : legacy);
    }

    /**
     * Legacy section-sign text. Hex colours are rewritten from the serializer's
     * short form to the vanilla section-sign sequence so plain String APIs such
     * as Player#ban keep them.
     */
    public static String section(String legacy) {
        String serialized = SECTION.serialize(component(legacy));
        Matcher matcher = SECTION_HEX.matcher(serialized);
        StringBuilder out = new StringBuilder(serialized.length());
        while (matcher.find()) {
            String hex = matcher.group(1).toLowerCase(Locale.ROOT);
            StringBuilder replacement = new StringBuilder("\u00A7x");
            for (int i = 0; i < hex.length(); i++) {
                replacement.append('\u00A7').append(hex.charAt(i));
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(replacement.toString()));
        }
        matcher.appendTail(out);
        return out.toString();
    }
}
