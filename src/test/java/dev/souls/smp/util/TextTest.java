package dev.souls.smp.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;

import org.junit.jupiter.api.Test;

import net.kyori.adventure.text.format.TextColor;

class TextTest {
    @Test
    void replacesKnownPlaceholdersAndLeavesUnknownOnes() {
        assertEquals("Alex took 2 from Sam (unknown %x%)",
                Text.apply("%killer% took %amount% from %victim% (unknown %x%)",
                        "killer", "Alex", "amount", 2, "victim", "Sam"));
        assertEquals("10/100", Text.apply("%souls%/%max%", Map.of("souls", 10, "max", 100)));
    }

    @Test
    void replacementTextIsNotTreatedAsAPattern() {
        assertEquals("cost $1 \\ and %player%", Text.apply("cost %value% and %player%", "value", "$1 \\"));
    }

    @Test
    void oddPlaceholderCountIsAProgrammingError() {
        assertThrows(IllegalArgumentException.class, () -> Text.apply("%a%", "a"));
    }

    @Test
    void translatesAmpersandAndHexColours() {
        assertEquals("\u00A7aGreen", Text.section("&aGreen"));
        assertEquals("\u00A78[§5SOULS\u00A78]", Text.section("&8[&5SOULS&8]"));
        assertEquals(TextColor.color(0xff00ff), Text.component("&#ff00ffHex").color());
        assertEquals("\u00A7x\u00A7f\u00A7f\u00A70\u00A70\u00A7f\u00A7fHex",
                Text.section("&#ff00ffHex"));
        assertEquals("\u00A7cRed \u00A7aGreen", Text.section("&cRed &aGreen"));
        assertEquals("plain", Text.section("plain"));
    }

    @Test
    void decimalFormattingTrimsInsignificantZeroes() {
        assertEquals("0", Numbers.decimal(0.0));
        assertEquals("1", Numbers.decimal(1.0));
        assertEquals("1.25", Numbers.decimal(1.25));
        assertEquals("1.5", Numbers.decimal(1.500));
        assertEquals("10", Numbers.decimal(10.0));
    }

    @Test
    void durationFormattingRoundsUpToWholeSeconds() {
        assertEquals("1s", Numbers.duration(1));
        assertEquals("1s", Numbers.duration(1000));
        assertEquals("2s", Numbers.duration(1001));
        assertEquals("1m 05s", Numbers.duration(65_000));
        assertEquals("1h 01m", Numbers.duration(3_660_000));
        assertEquals("0s", Numbers.duration(-5));
    }
}
