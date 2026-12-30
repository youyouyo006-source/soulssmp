package dev.souls.smp.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dev.souls.smp.util.Text;

public final class Messages {
    private final String prefix;
    private final Map<String, String> strings;
    private final Map<String, List<String>> lists;

    public Messages(String prefix, Map<String, String> strings, Map<String, List<String>> lists) {
        this.prefix = prefix == null ? "" : prefix;
        this.strings = Map.copyOf(strings);
        this.lists = Map.copyOf(lists);
    }

    public String raw(String key, Object... placeholders) {
        String value = strings.get(key);
        if (value == null) {
            return "&cMissing message: " + key;
        }
        return Text.apply(value, placeholders);
    }

    public String prefixed(String key, Object... placeholders) {
        String body = raw(key, placeholders);
        return prefix.isEmpty() ? body : prefix + " " + body;
    }

    public List<String> rawList(String key, Object... placeholders) {
        List<String> values = lists.get(key);
        if (values == null) {
            return List.of("&cMissing message list: " + key);
        }
        List<String> formatted = new ArrayList<>(values.size());
        for (String value : values) {
            formatted.add(Text.apply(value, placeholders));
        }
        return formatted;
    }
}
