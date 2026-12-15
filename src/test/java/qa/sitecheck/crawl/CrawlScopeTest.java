package qa.sitecheck.crawl;

import org.junit.jupiter.api.Test;
import qa.sitecheck.config.TestConfig;
import qa.sitecheck.config.TestConfigs;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests of {@link CrawlScope}: which addresses the crawler opens, and their normal form. */
class CrawlScopeTest {

    /**
     * The scope of a crawl of a base URL, with the default settings and a robots.txt.
     *
     * @param baseUrl the base URL
     * @param robots  the robots.txt text
     * @return the scope
     */
    private static CrawlScope scope(String baseUrl, String robots) {
        TestConfig config = TestConfigs.of(Map.of("baseUrl", baseUrl));
        return new CrawlScope(config, RobotsTxt.parse(200, robots));
    }

    /** One form for the same address: case of scheme and host, default port, empty path, fragment. */
    @Test
    void normalizesAddresses() {
        assertThat(CrawlScope.normalize("HTTPS://Example.COM:443#top")).hasValue("https://example.com/");
        assertThat(CrawlScope.normalize("http://example.com:8080/A?b=1")).hasValue("http://example.com:8080/A?b=1");
        assertThat(CrawlScope.normalize("mailto:someone@example.com")).isEmpty();
        assertThat(CrawlScope.normalize("http://exa mple.com")).isEmpty();
    }

    /** Pages of the site are in; other hosts, files, queries and unsafe paths are out. */
    @Test
    void keepsToTheSafePagesOfTheSite() {
        CrawlScope scope = scope("https://example.com", "");
        assertThat(scope.includes("https://www.example.com/about")).isTrue();
        assertThat(scope.why("https://other.com/")).hasValue("another host");
        assertThat(scope.why("https://example.com/brochure.pdf")).hasValue("a file");
        assertThat(scope.why("https://example.com/list?page=2")).hasValue("has a query (crawlQueries=false)");
        assertThat(scope.why("https://example.com/account/logout")).hasValue("matches unsafePaths");
        assertThat(scope.why("ftp://example.com/")).hasValue("not http(s)");
    }

    /** A base URL with a path limits the crawl to that section, not to every path that starts alike. */
    @Test
    void staysUnderTheBasePath() {
        CrawlScope scope = scope("https://example.com/blog", "");
        assertThat(scope.includes("https://example.com/blog")).isTrue();
        assertThat(scope.includes("https://example.com/blog/post-1")).isTrue();
        assertThat(scope.includes("https://example.com/blogger")).isFalse();
        assertThat(scope.includes("https://example.com/shop")).isFalse();
    }

    /** robots.txt is respected by default. */
    @Test
    void respectsRobotsTxt() {
        CrawlScope scope = scope("https://example.com", "User-agent: *\nDisallow: /private");
        assertThat(scope.why("https://example.com/private/x")).hasValue("disallowed by robots.txt");
    }
}
