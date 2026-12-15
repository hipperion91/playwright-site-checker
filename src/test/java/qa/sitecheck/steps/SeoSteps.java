package qa.sitecheck.steps;

import io.cucumber.java.en.Then;
import qa.sitecheck.context.HttpCheck;
import qa.sitecheck.context.Problems;
import qa.sitecheck.context.RequestGuard;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.crawl.CrawledPage;
import qa.sitecheck.crawl.RobotsTxt;
import qa.sitecheck.crawl.SiteCrawl;
import qa.sitecheck.crawl.SiteCrawler;
import qa.sitecheck.crawl.Sitemap;

import java.net.URI;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/** What search engines need: robots.txt, a sitemap, indexable pages, and the usual tags. */
public class SeoSteps {

    /** Titles longer than this are cut in search results. */
    private static final int LONG_TITLE = 70;

    private final TestContext context;

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public SeoSteps(TestContext context) {
        this.context = context;
    }

    /** A missing robots.txt is fine; a server error, or one that bans every robot from the whole site, is not. */
    @Then("robots.txt lets search engines in")
    public void robotsTxtLetsSearchEnginesIn() {
        RobotsTxt robots = SiteCrawler.shared().robots();
        context.attachText("robots.txt", "HTTP " + robots.status() + "\nRules for every robot: " + robots.rules()
                + "\nSitemaps: " + robots.sitemaps());
        assertThat(robots.status()).as("HTTP status of /robots.txt (a missing one is fine, a server error is not)")
                .isLessThan(500);
        assertThat(robots.disallowsEverything()).as("robots.txt disallows the whole site to every robot").isFalse();
    }

    /** The sitemap, if any, lists pages of this site that answer. Without one it is a warning. */
    @Then("the sitemap lists only working pages of the site")
    public void theSitemapListsWorkingPages() {
        SiteCrawl crawl = SiteCrawler.shared();
        Sitemap sitemap = crawl.sitemap();
        Problems problems = new Problems("Sitemap entries that do not work");
        if (!sitemap.exists()) {
            problems.warn("No sitemap found: neither robots.txt nor /sitemap.xml names one. Tried: "
                    + sitemap.locations());
        }
        // a sitemap robots.txt names must work; /sitemap.xml is only a guess when robots.txt names none
        sitemap.locations().forEach((location, status) -> {
            if (crawl.robots().sitemaps().contains(location)) {
                problems.check("sitemap " + location + " (named in robots.txt)",
                        () -> status >= 400 || status == 0 ? List.of("HTTP " + status) : List.of());
            }
        });
        for (String url : SiteCrawl.evenlySpread(sitemap.urls(), context.config().maxPages())) {
            if (problems.rateLimited(url, crawl.page(url).map(CrawledPage::status).orElse(0))) {
                continue;
            }
            problems.check(url, () -> {
                String host = hostOf(url);
                if (host == null || !context.config().isSiteHost(host)) {
                    return List.of("is not on " + context.config().host());
                }
                if (context.guard().judge("GET", url) != RequestGuard.Verdict.ALLOW) {
                    return List.of();
                }
                int status = crawl.page(url).map(CrawledPage::status)
                        .orElseGet(() -> HttpCheck.of(context.http(), url).status());
                return status >= 300 || status == 0
                        ? List.of("HTTP " + status + (status < 400 ? ": a sitemap lists final addresses only" : ""))
                        : List.of();
            });
        }
        problems.assertNone(context);
    }

    /** The home page does not ask search engines to stay away (noindex meta tag or X-Robots-Tag header). */
    @Then("the home page can be indexed by search engines")
    public void theHomePageCanBeIndexed() {
        Optional<CrawledPage> home = SiteCrawler.shared().page(context.config().baseUrl() + "/");
        assertThat(home).as("the home page in the crawl").isPresent();
        assertThat(home.get().isNoIndex()).as("home page has noindex (robots meta tag or X-Robots-Tag)").isFalse();
    }

    /** Title length, meta description, canonical link and a single H1: warnings, as search engines cope without. */
    @Then("pages missing the usual search tags are reported")
    public void searchTagsAreReported() {
        Problems problems = new Problems("Search tags");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            problems.check(page.path(), List::of);
            String where = page.path() + ": ";
            if (page.title().length() > LONG_TITLE) {
                problems.warn(where + "title has " + page.title().length() + " characters, search results show ~"
                        + LONG_TITLE);
            }
            if (page.meta("description").filter(d -> !d.isEmpty()).isEmpty()) {
                problems.warn(where + "no meta description");
            }
            if (page.canonical().isEmpty()) {
                problems.warn(where + "no canonical link");
            }
            int h1 = page.headings().size();
            if (h1 != 1) {
                problems.warn(where + h1 + " H1 headings, one is usual");
            }
        }
        problems.assertNone(context);
    }

    /**
     * Reads the host of a URL.
     *
     * @param url the URL
     * @return its host, or null when it has none or cannot be parsed
     */
    private static String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
