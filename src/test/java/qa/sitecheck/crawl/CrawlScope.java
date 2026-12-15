package qa.sitecheck.crawl;

import qa.sitecheck.config.TestConfig;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;

/**
 * Which addresses the crawler opens: pages of the site's own host (with or without {@code www.}) under the base URL's
 * path, without a query unless {@code crawlQueries}, never an {@code unsafePaths} match, never a file, and, when
 * {@code respectRobotsTxt}, never what robots.txt disallows. Pure, so {@code CrawlScopeTest} covers it.
 */
public final class CrawlScope {

    private final TestConfig config;
    private final RobotsTxt robots;
    private final String basePath;

    /**
     * The scope of one run.
     *
     * @param config the run's configuration
     * @param robots the site's robots.txt
     */
    public CrawlScope(TestConfig config, RobotsTxt robots) {
        this.config = config;
        this.robots = robots;
        String path = URI.create(config.baseUrl()).getRawPath();
        this.basePath = path == null ? "" : path;
    }

    /**
     * Puts an address in the one form the crawler compares: lower-case scheme and host, no default port, no fragment,
     * {@code /} for an empty path.
     *
     * @param url an absolute address
     * @return its normal form, or empty when it cannot be parsed
     */
    public static Optional<String> normalize(String url) {
        try {
            URI uri = URI.create(url.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return Optional.empty();
            }
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            boolean defaultPort = port == -1 || (scheme.equals("http") && port == 80)
                    || (scheme.equals("https") && port == 443);
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            return Optional.of(scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT)
                    + (defaultPort ? "" : ":" + port) + path
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * Decides whether the crawler opens an address.
     *
     * @param url an absolute address, normalized or not
     * @return true when it is a page of the site that the crawl covers
     */
    public boolean includes(String url) {
        return why(url).isEmpty();
    }

    /**
     * Explains why an address is left out, for the report.
     *
     * @param url an absolute address
     * @return the reason, or empty when the crawl covers it
     */
    public Optional<String> why(String url) {
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            return Optional.of("not a valid address");
        }
        if (uri.getScheme() == null || !uri.getScheme().toLowerCase(Locale.ROOT).matches("https?")) {
            return Optional.of("not http(s)");
        }
        if (!config.isSiteHost(uri.getHost())) {
            return Optional.of("another host");
        }
        String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
        String pathAndQuery = path + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        if (!basePath.isEmpty() && !path.equals(basePath) && !path.startsWith(basePath + "/")) {
            return Optional.of("outside " + basePath);
        }
        if (uri.getRawQuery() != null && !config.crawlQueries()) {
            return Optional.of("has a query (crawlQueries=false)");
        }
        if (LinkKind.FILE_EXTENSION.matcher(path).find()) {
            return Optional.of("a file");
        }
        if (config.unsafePaths().matcher(pathAndQuery).find()) {
            return Optional.of("matches unsafePaths");
        }
        if (config.respectRobotsTxt() && !robots.allows(pathAndQuery)) {
            return Optional.of("disallowed by robots.txt");
        }
        return Optional.empty();
    }
}
