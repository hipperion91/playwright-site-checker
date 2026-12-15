package qa.sitecheck.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Test run configuration.
 * <p>
 * Every key is resolved in this order, first match wins:
 * <ol>
 *     <li>JVM system property, e.g. {@code -DbaseUrl=https://example.com}</li>
 *     <li>environment variable in UPPER_SNAKE_CASE, e.g. {@code BASE_URL=https://example.com}</li>
 *     <li>{@code config.properties} on the classpath</li>
 * </ol>
 * Only {@code baseUrl} has to be given: every other key has a default in {@code config.properties}.
 */
public final class TestConfig {

    private static final String FILE = "config.properties";
    private static final TestConfig INSTANCE = new TestConfig(loadFile());

    private final UnaryOperator<String> lookup;

    /**
     * Reads the system properties, the environment and the file, in that order.
     *
     * @param fileProperties the contents of {@code config.properties}, the last fallback of every key
     */
    private TestConfig(Properties fileProperties) {
        this(key -> Optional.ofNullable(System.getProperty(key))
                .or(() -> Optional.ofNullable(System.getenv(toEnvName(key))))
                .orElse(fileProperties.getProperty(key)));
    }

    /**
     * A configuration read from any source: unit tests pass a map's {@code get}.
     *
     * @param lookup gives a key's value, or null when the key is not set
     */
    TestConfig(UnaryOperator<String> lookup) {
        this.lookup = lookup;
    }

    /** @return the configuration of this run, shared by every thread */
    public static TestConfig get() {
        return INSTANCE;
    }

    /**
     * The site under test. A bare host name is read as https: {@code example.com} is {@code https://example.com}.
     *
     * @return the start address without a trailing slash, e.g. {@code https://example.com} or
     *         {@code https://example.com/shop}
     * @throws IllegalStateException when it is not set or is not an http(s) address
     */
    public String baseUrl() {
        String url = value("baseUrl").orElseThrow(() -> new IllegalStateException(
                "Tell the tests which site to check: ./mvnw test -DbaseUrl=https://your.site "
                        + "(or the BASE_URL environment variable, or baseUrl in " + FILE + ")"));
        if (!url.matches("(?i)^https?://.*")) {
            url = "https://" + url;
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("baseUrl is not a valid address: " + url, e);
        }
        if (uri.getHost() == null) {
            throw new IllegalStateException("baseUrl has no host name: " + url);
        }
        return url.replaceAll("[?#].*$", "").replaceAll("/+$", "");
    }

    /** @return scheme, host and port of {@link #baseUrl()}, e.g. {@code https://example.com} */
    public String origin() {
        URI uri = URI.create(baseUrl());
        return uri.getScheme() + "://" + uri.getRawAuthority();
    }

    /** @return the host name of {@link #baseUrl()}, lower case, e.g. {@code example.com} */
    public String host() {
        return URI.create(baseUrl()).getHost().toLowerCase(Locale.ROOT);
    }

    /**
     * The pages the crawler follows: the site's own host, with or without {@code www.}.
     *
     * @param host a host name, or null for a URL without one
     * @return true for the site's host or its www twin, case-insensitively
     */
    public boolean isSiteHost(String host) {
        return host != null && withoutWww(host).equals(withoutWww(host()));
    }

    /**
     * Code the site owns, for console errors: its host and every subdomain (e.g. {@code cdn.example.com}).
     *
     * @param host a host name, or null for a URL without one
     * @return true for the site's domain and its subdomains
     */
    public boolean isFirstParty(String host) {
        if (host == null) {
            return false;
        }
        String site = withoutWww(host());
        String candidate = host.toLowerCase(Locale.ROOT);
        return candidate.equals(site) || candidate.endsWith("." + site);
    }

    /** @return the browser engine this run uses */
    public BrowserName browser() {
        return BrowserName.from(required("browser"));
    }

    /** @return the phone that {@code @mobile} scenarios emulate */
    public MobileDevice mobileDevice() {
        return MobileDevice.from(required("mobileDevice"));
    }

    /** @return false to watch the browser work */
    public boolean headless() {
        return Boolean.parseBoolean(required("headless"));
    }

    /** @return the default timeout for actions and web-first assertions, in milliseconds */
    public double timeoutMs() {
        return Double.parseDouble(required("timeout"));
    }

    /** @return the timeout for page loads and HTTP requests, in milliseconds */
    public double navigationTimeoutMs() {
        return Double.parseDouble(required("navigationTimeout"));
    }

    /** @return the pause Playwright makes before every action, in milliseconds: above 0 only to watch a run */
    public double slowMoMs() {
        return Double.parseDouble(required("slowMo"));
    }

    /** @return the most pages the crawler opens */
    public int maxPages() {
        return Integer.parseInt(required("maxPages"));
    }

    /** @return true to follow links with a query string ({@code ?page=2}), which can multiply the pages */
    public boolean crawlQueries() {
        return Boolean.parseBoolean(required("crawlQueries"));
    }

    /** @return true to leave out the paths that robots.txt disallows */
    public boolean respectRobotsTxt() {
        return Boolean.parseBoolean(required("respectRobotsTxt"));
    }

    /**
     * Paths that do something on a plain GET (sign out, unsubscribe, delete): never crawled, and aborted by the guard
     * when a page asks for them.
     *
     * @return the pattern, searched in the path and query
     */
    public Pattern unsafePaths() {
        return Pattern.compile(required("unsafePaths"));
    }

    /** @return paths to check besides those the crawler finds, e.g. pages no menu links to */
    public List<String> extraPaths() {
        return value("extraPaths").map(v -> Arrays.stream(v.split(",")).map(String::trim)
                .filter(p -> !p.isEmpty()).toList()).orElse(List.of());
    }

    /**
     * Whether the browser may send what could change data: POST, PUT, DELETE, PATCH. Only for a test site of your own.
     *
     * @return true when the guard lets writes through
     */
    public boolean allowWrites() {
        return Boolean.parseBoolean(required("allowWrites"));
    }

    /** @return true to abort analytics and ad trackers, so test runs never show up in the site's statistics */
    public boolean blockTrackers() {
        return Boolean.parseBoolean(required("blockTrackers"));
    }

    /** @return the most external links checked in one run */
    public int maxExternalLinks() {
        return Integer.parseInt(required("maxExternalLinks"));
    }

    /** @return the most pages opened again on a phone */
    public int mobilePages() {
        return Integer.parseInt(required("mobilePages"));
    }

    /** @return the most different forms tried */
    public int maxForms() {
        return Integer.parseInt(required("maxForms"));
    }

    /** @return a page that takes longer to load is reported as a warning, in milliseconds */
    public long slowPageMs() {
        return Long.parseLong(required("slowPageMs"));
    }

    /**
     * Reads a key that must have a value.
     *
     * @param key the key, in camelCase
     * @return its trimmed value
     * @throws IllegalStateException when no source sets it; the message names all three places to set it
     */
    private String required(String key) {
        return value(key).orElseThrow(() -> new IllegalStateException(
                "Missing configuration '" + key + "' (system property, env var " + toEnvName(key) + " or " + FILE
                        + ")"));
    }

    /**
     * Looks a key up; a blank value counts as not set.
     *
     * @param key the key, in camelCase
     * @return the value, trimmed
     */
    private Optional<String> value(String key) {
        return Optional.ofNullable(lookup.apply(key)).map(String::trim).filter(v -> !v.isEmpty());
    }

    /**
     * Drops a leading {@code www.}.
     *
     * @param host a host name
     * @return the host in lower case, without {@code www.}
     */
    private static String withoutWww(String host) {
        return host.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", "");
    }

    /**
     * Names the environment variable of a key: {@code baseUrl} becomes {@code BASE_URL}.
     *
     * @param key the key, in camelCase
     * @return the key in UPPER_SNAKE_CASE
     */
    static String toEnvName(String key) {
        return key.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase(Locale.ROOT);
    }

    /**
     * Reads {@code config.properties} as UTF-8; a missing file is allowed, every key can come from elsewhere.
     *
     * @return the file's keys, or none
     * @throws UncheckedIOException when the file exists but cannot be read
     */
    private static Properties loadFile() {
        Properties properties = new Properties();
        try (InputStream in = TestConfig.class.getClassLoader().getResourceAsStream(FILE)) {
            if (in != null) {
                properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + FILE, e);
        }
        return properties;
    }

    /** @return the settings that matter when reading a log */
    @Override
    public String toString() {
        return "TestConfig{baseUrl=" + baseUrl() + ", browser=" + browser() + ", headless=" + headless()
                + ", maxPages=" + maxPages() + ", allowWrites=" + allowWrites() + "}";
    }
}
