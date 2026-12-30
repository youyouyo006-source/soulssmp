package dev.souls.smp.util;

import java.util.Locale;

public final class Numbers {
    private Numbers() {
    }

    /**
     * Formats a damage number with at most two decimals and no trailing zeroes.
     */
    public static String decimal(double value) {
        String formatted = String.format(Locale.ROOT, "%.2f", value);
        if (formatted.indexOf('.') < 0) {
            return formatted;
        }
        int end = formatted.length();
        while (end > 0 && formatted.charAt(end - 1) == '0') {
            end--;
        }
        if (end > 0 && formatted.charAt(end - 1) == '.') {
            end--;
        }
        return formatted.substring(0, end);
    }

    public static String duration(long millis) {
        long seconds = Math.max(0, (millis + 999) / 1000);
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%dh %02dm", hours, minutes);
        }
        if (minutes > 0) {
            return String.format(Locale.ROOT, "%dm %02ds", minutes, secs);
        }
        return secs + "s";
    }
}
