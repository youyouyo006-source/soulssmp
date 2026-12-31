package dev.souls.smp.util;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dev.souls.smp.config.Settings.AbilitiesSettings;
import dev.souls.smp.config.Settings.AbilityDefinition;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;

public final class Text {
    /**
     * Icon names in glyph order. These must match the bitmap row in the bundled
     * resource pack (assets/souls/font/icons.json and textures/font/icons.png).
     */
    public static final List<String> ICON_NAMES = List.of(
            "mace", "trident", "sword", "bow", "axe", "kaboom", "soul", "shard");

    private static final char ICON_START = '\uE000';
    private static final Key ICON_FONT = Key.key("souls", "icons");
    private static final Pattern TOKEN = Pattern.compile("%([a-zA-Z0-9_]+)%");
    private static final Pattern ICON_TOKEN = Pattern.compile(":(" + String.join("|", ICON_NAMES) + "):");
    private static final TextReplacementConfig ICON_REPLACEMENT = TextReplacementConfig.builder()
            .match(ICON_TOKEN)
            .replacement((match, builder) -> iconComponent(match.group(1)))
            .build();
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

    public static boolean isIcon(String name) {
        return ICON_NAMES.contains(name);
    }

    /**
     * Resolves an ability id to its display name, falling back to the default
     * ability when the stored id no longer exists in the config.
     */
    public static String abilityName(AbilitiesSettings abilities, String abilityId) {
        AbilityDefinition definition = resolveAbility(abilities, abilityId);
        return definition == null ? "&7None" : definition.name();
    }

    /**
     * Icon token followed by the display name, ready to be parsed with
     * {@link #component(String)}.
     */
    public static String abilityLabel(AbilitiesSettings abilities, String abilityId) {
        AbilityDefinition definition = resolveAbility(abilities, abilityId);
        if (definition == null) {
            return "&7None";
        }
        return ":" + definition.icon() + ": " + definition.name();
    }

    private static AbilityDefinition resolveAbility(AbilitiesSettings abilities, String abilityId) {
        if (abilities == null) {
            return null;
        }
        AbilityDefinition definition = abilities.ability(abilityId);
        if (definition == null) {
            definition = abilities.ability(abilities.defaultAbility());
        }
        return definition;
    }

    /**
     * Returns the token that config messages use for an icon, for example
     * {@code :kaboom:}.
     */
    public static String iconToken(String name) {
        if (!isIcon(name)) {
            throw new IllegalArgumentException("Unknown icon: " + name);
        }
        return ":" + name + ":";
    }

    public static String iconGlyph(String name) {
        int index = ICON_NAMES.indexOf(name);
        if (index < 0) {
            throw new IllegalArgumentException("Unknown icon: " + name);
        }
        return String.valueOf((char) (ICON_START + index));
    }

    private static Component iconComponent(String name) {
        // White keeps the glyph's own pixels untinted; the icon font is only
        // defined by the bundled resource pack, so it is forced explicitly.
        Style style = Style.style().font(ICON_FONT).color(TextColor.color(0xFFFFFF)).build();
        return Component.text(iconGlyph(name), style);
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

    /**
     * Parses legacy colour codes and replaces every known {@code :icon:} token
     * with a glyph from the bundled resource pack font.
     */
    public static Component component(String legacy) {
        Component parsed = AMPERSAND.deserialize(legacy == null ? "" : legacy);
        return parsed.replaceText(ICON_REPLACEMENT);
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
