package qa.sitecheck.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;

/** Configurations for unit tests: the defaults of {@code config.properties}, with some keys replaced. */
public final class TestConfigs {

    /** Only static methods: never instantiated. */
    private TestConfigs() {
    }

    /**
     * Builds a configuration that ignores system properties and the environment, so unit tests give the same result
     * on every machine.
     *
     * @param overrides the keys to set, e.g. {@code baseUrl}
     * @return the defaults with the overrides on top
     * @throws UncheckedIOException when config.properties cannot be read
     */
    public static TestConfig of(Map<String, String> overrides) {
        Properties defaults = new Properties();
        try (InputStream in = TestConfigs.class.getClassLoader().getResourceAsStream("config.properties")) {
            if (in != null) {
                defaults.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new TestConfig(key -> overrides.containsKey(key) ? overrides.get(key) : defaults.getProperty(key));
    }
}
