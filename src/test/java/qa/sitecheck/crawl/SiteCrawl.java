package qa.sitecheck.crawl;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Result of one {@link SiteCrawler} run: every page opened, robots.txt, the sitemap, and whether the page cap was hit.
 * Plain, immutable data, safe to share between scenarios running on different threads.
 */
public final class SiteCrawl {

    private final Map<String, CrawledPage> pagesByUrl;
    private final List<CrawledPage> htmlPages;
    private final RobotsTxt robots;
    private final Sitemap sitemap;
    private final boolean truncated;
    private final long durationMs;

    /**
     * Keeps an unmodifiable copy of a crawl's result.
     *
     * @param pagesByUrl every page opened, by normalized address, in crawl order
     * @param robots     the site's robots.txt
     * @param sitemap    the site's sitemap
     * @param truncated  whether the page cap was reached with pages left to open
     * @param durationMs how long the crawl took
     */
    SiteCrawl(Map<String, CrawledPage> pagesByUrl, RobotsTxt robots, Sitemap sitemap, boolean truncated,
              long durationMs) {
        this.pagesByUrl = Collections.unmodifiableMap(new LinkedHashMap<>(pagesByUrl));
        this.htmlPages = pagesByUrl.values().stream().filter(CrawledPage::isHtml).filter(CrawledPage::ok).toList();
        this.robots = robots;
        this.sitemap = sitemap;
        this.truncated = truncated;
        this.durationMs = durationMs;
    }

    /** @return every page opened, HTML or not, whatever its status, in crawl order */
    public Collection<CrawledPage> pages() {
        return pagesByUrl.values();
    }

    /** @return the HTML pages that answered 2xx, in crawl order */
    public List<CrawledPage> htmlPages() {
        return htmlPages;
    }

    /**
     * Finds a page that was opened.
     *
     * @param url the address, in any form
     * @return the page, or empty when it was not opened
     */
    public Optional<CrawledPage> page(String url) {
        return CrawlScope.normalize(url).map(pagesByUrl::get);
    }

    /** @return the site's robots.txt */
    public RobotsTxt robots() {
        return robots;
    }

    /** @return the site's sitemap */
    public Sitemap sitemap() {
        return sitemap;
    }

    /** @return true when the page cap was reached before every page was opened */
    public boolean truncated() {
        return truncated;
    }

    /** @return every link of every HTML page, including duplicates */
    public Stream<PageLink> allLinks() {
        return htmlPages.stream().flatMap(p -> p.links().stream());
    }

    /**
     * Groups the links by target (fragment removed), each with the pages that link to it.
     *
     * @param filter which links count
     * @return the targets, sorted, each with the paths of the pages that link to it
     */
    public Map<String, Set<String>> uniqueTargets(Predicate<PageLink> filter) {
        return allLinks().filter(filter).collect(Collectors.groupingBy(PageLink::urlWithoutFragment, TreeMap::new,
                Collectors.mapping(link -> CrawledPage.pathOf(link.sourcePage()),
                        Collectors.toCollection(TreeSet::new))));
    }

    /**
     * Takes a fixed sample, the same in every run for the same list.
     *
     * @param items the list
     * @param count how many items to take
     * @param <T>   the type of the items
     * @return {@code count} items evenly spread over the list; the whole list when it is shorter
     */
    public static <T> List<T> evenlySpread(List<T> items, int count) {
        if (items.size() <= count) {
            return items;
        }
        return IntStream.range(0, count).mapToObj(i -> items.get((int) ((long) i * items.size() / count))).toList();
    }

    /** @return a few lines for the report: pages, statuses, links, sitemap, robots.txt */
    public String summary() {
        Map<Integer, Long> byStatus = pagesByUrl.values().stream()
                .collect(Collectors.groupingBy(CrawledPage::status, TreeMap::new, Collectors.counting()));
        return "Pages opened: " + pagesByUrl.size() + (truncated ? " (maxPages reached: more pages exist)" : "")
                + " in " + durationMs / 1000 + " s\n"
                + "By status: " + byStatus + "\n"
                + "HTML pages checked: " + htmlPages.size() + "\n"
                + "Links found: " + allLinks().count() + "\n"
                + "robots.txt: HTTP " + robots.status() + ", " + robots.rules().size() + " rule(s) for every robot\n"
                + "Sitemap: " + sitemap.locations() + ", " + sitemap.urls().size() + " URL(s)";
    }
}
