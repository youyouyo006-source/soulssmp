package dev.souls.smp;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

public final class TestConfigs {
    private TestConfigs() {
    }

    public static Reader defaults() {
        return new InputStreamReader(defaultsStream(), StandardCharsets.UTF_8);
    }

    public static InputStream defaultsStream() {
        return Objects.requireNonNull(
                TestConfigs.class.getClassLoader().getResourceAsStream("config.yml"),
                "bundled config.yml"
        );
    }
}
