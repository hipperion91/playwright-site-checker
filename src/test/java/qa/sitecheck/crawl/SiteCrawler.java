package qa.sitecheck.crawl;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitUntilState;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qa.sitecheck.config.TestConfig;
import qa.sitecheck.context.BrowserSessions;
import qa.sitecheck.context.ConsoleErrorCollector;
import qa.sitecheck.context.GuardedContexts;
import qa.sitecheck.context.HttpCheck;
import qa.sitecheck.context.RequestGuard;

import java.net.URI;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Breadth-first crawl of the site in a real browser, so pages built by scripts (single-page apps) are seen as a visitor
 * sees them. It starts at the base URL, the {@code extraPaths} and the sitemap, follows the links that
 * {@link CrawlScope} covers, and stops after {@code maxPages}. Each page's status, headers, load time, rendered DOM,
 * links, errors, broken images and insecure loads are kept, so most checks never open the page again.
 * <p>
 * The crawl runs once per test run ({@link #shared()}), through the same {@link RequestGuard} as every scenario.
 */
public final class SiteCrawler {

    private static final Logger LOG = LoggerFactory.getLogger(SiteCrawler.class);
    /** The longest wait for the network to go quiet after the load event: some pages poll forever. */
    private static final double NETWORK_IDLE_MS = 3_000;
    /** Scrolls down so lazy images load, then waits for the images that started, at most 5 seconds. */
    private static final String LOAD_IMAGES = """
            async () => {
              window.scrollTo(0, document.body ? document.body.scrollHeight : 0);
              const pending = [...document.images].filter(img => !img.complete).map(img => new Promise(done => {
                img.addEventListener('load', done, {once: true});
                img.addEventListener('error', done, {once: true});
              }));
              await Promise.race([Promise.all(pending), new Promise(done => setTimeout(done, 5000))]);
              window.scrollTo(0, 0);
            }""";
    /** Images that loaded without a picture; SVGs without a size report a width of 0, so they are left out. */
    private static final String BROKEN_IMAGES = """
            () => [...document.images]
              .filter(img => img.complete && img.naturalWidth === 0 && (img.currentSrc || img.src))
              .map(img => img.currentSrc || img.src)
              .filter(src => !/\\.svg([?#]|$)/i.test(src) && !src.startsWith('data:'))""";

    private static SiteCrawl shared;
    private static RuntimeException failure;

    /** Holds static methods only. */
    private SiteCrawler() {
    }

    /**
     * The crawl of this test run, made on first use. A failed crawl is not retried by every later scenario: they all
     * report the first failure.
     *
     * @return the crawl
     * @throws IllegalStateException when the crawl failed, now or earlier in the run
     */
    public static synchronized SiteCrawl shared() {
        if (shared == null && failure == null) {
            try {
                shared = crawl(TestConfig.get());
            } catch (RuntimeException e) {
                failure = e;
            }
        }
        if (failure != null) {
            throw new IllegalStateException("The crawl of the site failed earlier in this run", failure);
        }
        return shared;
    }

    /**
     * Lets the page finish what it does after the load event: network requests (at most a few seconds) and lazy
     * images.
     *
     * @param page a page that has just loaded
     */
    public static void settle(Page page) {
        try {
            page.waitForLoadState(LoadState.NETWORKIDLE,
                    new Page.WaitForLoadStateOptions().setTimeout(NETWORK_IDLE_MS));
        } catch (PlaywrightException stillBusy) {
            // a page that keeps polling is checked as it is now
        }
        try {
            page.evaluate(LOAD_IMAGES);
        } catch (PlaywrightException navigatedAway) {
            // the page redirected itself while its images loaded: checked as it is now
        }
    }

    /**
     * Crawls breadth-first.
     *
     * @param config the run's configuration
     * @return the crawl
     * @throws IllegalStateException when the start page cannot be opened at all
     */
    private static SiteCrawl crawl(TestConfig config) {
        long started = System.currentTimeMillis();
        RobotsTxt robots = readRobots(config);
        Sitemap sitemap = Sitemap.load(BrowserSessions.siteHttp(), config.origin(), robots.sitemaps());
        CrawlScope scope = new CrawlScope(config, robots);

        Deque<String> queue = new ArrayDeque<>();
        Set<String> queued = new HashSet<>();
        // the start page is opened whatever the scope says: it is the page the run was asked to check
        CrawlScope.normalize(config.baseUrl() + "/").ifPresent(start -> {
            queue.add(start);
            queued.add(start);
        });
        config.extraPaths().forEach(path -> enqueue(config.origin() + (path.startsWith("/") ? "" : "/") + path,
                scope, queue, queued));
        sitemap.urls().forEach(url -> enqueue(url, scope, queue, queued));

        Map<String, CrawledPage> pages = new LinkedHashMap<>();
        RequestGuard guard = new RequestGuard(config);
        BrowserContext context = GuardedContexts.open(guard, false);
        try {
            Page page = context.newPage();
            ConsoleErrorCollector console = ConsoleErrorCollector.attach(page, guard::aborted);
            List<String> insecure = new CopyOnWriteArrayList<>();
            boolean https = config.baseUrl().startsWith("https:");
            page.onRequest(request -> {
                if (https && request.url().startsWith("http:")) {
                    insecure.add(request.url());
                }
            });
            while (!queue.isEmpty() && pages.size() < config.maxPages()) {
                String url = queue.removeFirst();
                console.clear();
                insecure.clear();
                CrawledPage crawled = open(page, url, console, insecure);
                if (pages.isEmpty() && crawled.status() == 0) {
                    throw new IllegalStateException("The start page " + url + " did not load: " + crawled.error());
                }
                pages.put(url, crawled);
                // a redirect lands on another address: do not open that one again
                CrawlScope.normalize(crawled.finalUrl()).ifPresent(queued::add);
                if (crawled.ok() && crawled.isHtml() && config.isSiteHost(URI.create(crawled.finalUrl()).getHost())) {
                    crawled.links().stream().filter(link -> link.kind() == LinkKind.PAGE)
                            .forEach(link -> enqueue(link.urlWithoutFragment(), scope, queue, queued));
                }
                LOG.info("[{}/{}] HTTP {} {} ({} ms)", pages.size(), config.maxPages(), crawled.status(), url,
                        crawled.loadMs());
            }
        } finally {
            context.close();
        }
        SiteCrawl crawl = new SiteCrawl(pages, robots, sitemap, !queue.isEmpty(), System.currentTimeMillis() - started);
        LOG.info("Crawl done:\n{}", crawl.summary());
        return crawl;
    }

    /**
     * Opens one page and records everything the checks need.
     *
     * @param page     the crawler's page
     * @param url      the address to open
     * @param console  the page's error collector, emptied before
     * @param insecure the http:// files loaded, emptied before
     * @return the page as the visitor got it
     */
    private static CrawledPage open(Page page, String url, ConsoleErrorCollector console, List<String> insecure) {
        long start = System.currentTimeMillis();
        Response response;
        try {
            response = page.navigate(url, new Page.NavigateOptions().setWaitUntil(WaitUntilState.LOAD));
        } catch (PlaywrightException e) {
            // e.g. a link to a download, or a page that never finishes loading: ask over HTTP what it is
            HttpCheck check = HttpCheck.of(BrowserSessions.siteHttp(), url);
            String reason = firstLine(e.getMessage());
            return new CrawledPage(url, url, check.status(), check.contentType(), Map.of(),
                    System.currentTimeMillis() - start, null, List.of(), List.of(), List.of(), List.of(), reason);
        }
        long loadMs = System.currentTimeMillis() - start;
        int status = response == null ? 200 : response.status();
        Map<String, String> headers = response == null ? Map.of() : Map.copyOf(response.allHeaders());
        String contentType = headers.getOrDefault("content-type", "");
        Document document = null;
        List<PageLink> links = List.of();
        List<String> broken = List.of();
        if (contentType.isEmpty() || contentType.contains("html")) {
            settle(page);
            document = Jsoup.parse(page.content(), page.url());
            links = extractLinks(url, document);
            broken = brokenImages(page);
        }
        List<String> errors = console.firstPartyProblems().stream().map(Object::toString).toList();
        return new CrawledPage(url, page.url(), status, contentType, headers, loadMs, document, links, errors,
                broken, List.copyOf(insecure), "");
    }

    /**
     * Lists the images that failed.
     *
     * @param page the page, settled
     * @return the addresses of the images without a picture
     */
    @SuppressWarnings("unchecked") // evaluate() returns Object; the script returns an array of strings
    private static List<String> brokenImages(Page page) {
        try {
            return List.copyOf((List<String>) page.evaluate(BROKEN_IMAGES));
        } catch (PlaywrightException navigatedAway) {
            return List.of();
        }
    }

    /**
     * Reads robots.txt; a site without one allows everything.
     *
     * @param config the run's configuration
     * @return its rules
     */
    private static RobotsTxt readRobots(TestConfig config) {
        try {
            APIResponse response = BrowserSessions.siteHttp().get(config.origin() + "/robots.txt");
            try {
                return response.ok() ? RobotsTxt.parse(response.status(), response.text())
                        : RobotsTxt.none(response.status());
            } finally {
                response.dispose();
            }
        } catch (PlaywrightException e) {
            return RobotsTxt.none(0);
        }
    }

    /**
     * Queues a page once, if the crawl covers it.
     *
     * @param url    the page's address
     * @param scope  the crawl's rules
     * @param queue  the pages still to open
     * @param queued every page ever queued
     */
    private static void enqueue(String url, CrawlScope scope, Deque<String> queue, Set<String> queued) {
        CrawlScope.normalize(url).filter(scope::includes).filter(queued::add).ifPresent(queue::addLast);
    }

    /**
     * Lists every hyperlink of a page.
     *
     * @param pageUrl  the page's address
     * @param document the page's DOM
     * @return the links, in order
     */
    private static List<PageLink> extractLinks(String pageUrl, Document document) {
        TestConfig config = TestConfig.get();
        List<PageLink> links = new ArrayList<>();
        for (Element anchor : document.select("a[href]")) {
            String raw = anchor.attr("href");
            String absolute = anchor.absUrl("href");
            URI uri = null;
            try {
                uri = absolute.isEmpty() ? null : URI.create(absolute);
            } catch (IllegalArgumentException e) {
                // left null: reported as INVALID
            }
            links.add(new PageLink(pageUrl, absolute.isEmpty() ? raw : absolute, raw, accessibleText(anchor),
                    LinkKind.of(raw, uri, config::isSiteHost), anchor.attr("target"), anchor.attr("rel")));
        }
        return List.copyOf(links);
    }

    /**
     * Reads a link's accessible text as a screen reader would, roughly: aria-label, aria-labelledby, text, image alt,
     * then title.
     *
     * @param anchor the link
     * @return the text, or empty when the link has none
     */
    static String accessibleText(Element anchor) {
        String label = anchor.attr("aria-label");
        if (!label.isBlank()) {
            return label.trim();
        }
        String labelledBy = anchor.attr("aria-labelledby");
        if (!labelledBy.isBlank() && anchor.ownerDocument() != null) {
            Element named = anchor.ownerDocument().getElementById(labelledBy.trim().split("\\s+")[0]);
            if (named != null && !named.text().isBlank()) {
                return named.text().trim();
            }
        }
        String text = anchor.text().trim();
        if (!text.isEmpty()) {
            return text;
        }
        return anchor.select("img[alt], svg[aria-label], [role=img][aria-label]").stream()
                .map(e -> e.hasAttr("alt") ? e.attr("alt") : e.attr("aria-label"))
                .filter(alt -> !alt.isBlank()).findFirst()
                .orElse(anchor.attr("title").trim());
    }

    /**
     * Keeps the first line of a driver error.
     *
     * @param message the error's message, possibly null
     * @return its first line
     */
    private static String firstLine(String message) {
        return message == null ? "" : message.lines().findFirst().orElse("");
    }
}
