package qa.sitecheck.crawl;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests of {@link RobotsTxt}: groups, wildcards, the longest match, sitemaps. */
class RobotsTxtTest {

    private static final String FILE = """
            # comments are ignored
            User-agent: Googlebot
            Disallow: /only-google-may-not

            User-agent: Bingbot
            User-agent: *
            Disallow: /private/
            Allow: /private/press
            Disallow: /*.pdf$
            Disallow: /search?
            Disallow:

            Sitemap: https://example.com/sitemap.xml
            """;

    /** Only the group for every robot counts, including when it shares lines with another robot. */
    @Test
    void readsTheGroupForEveryRobot() {
        RobotsTxt robots = RobotsTxt.parse(200, FILE);
        assertThat(robots.allows("/only-google-may-not")).isTrue();
        assertThat(robots.allows("/private/page")).isFalse();
        assertThat(robots.sitemaps()).containsExactly("https://example.com/sitemap.xml");
    }

    /** The longest matching rule wins, so Allow can open a door in a Disallow. */
    @Test
    void longestMatchWins() {
        RobotsTxt robots = RobotsTxt.parse(200, FILE);
        assertThat(robots.allows("/private/press/2024")).isTrue();
        assertThat(robots.allows("/private/")).isFalse();
    }

    /** {@code *} matches anything, {@code $} anchors the end. */
    @Test
    void wildcardsAndEndAnchor() {
        RobotsTxt robots = RobotsTxt.parse(200, FILE);
        assertThat(robots.allows("/files/report.pdf")).isFalse();
        assertThat(robots.allows("/files/report.pdf?download=1")).isTrue();
        assertThat(robots.allows("/search?q=x")).isFalse();
        assertThat(robots.allows("/search")).isTrue();
    }

    /** "Disallow: /" for every robot closes the whole site; a missing file closes nothing. */
    @Test
    void disallowEverything() {
        assertThat(RobotsTxt.parse(200, "User-agent: *\nDisallow: /").disallowsEverything()).isTrue();
        // the home page alone stays open: robots may still read it
        assertThat(RobotsTxt.parse(200, "User-agent: *\nDisallow: /\nAllow: /$").disallowsEverything()).isFalse();
        assertThat(RobotsTxt.none(404).disallowsEverything()).isFalse();
        assertThat(RobotsTxt.none(404).allows("/anything")).isTrue();
    }
}
