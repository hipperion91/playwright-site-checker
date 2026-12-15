package qa.sitecheck.crawl;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.PlaywrightException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The site's XML sitemap: the ones robots.txt names, or {@code /sitemap.xml}. A sitemap index is followed one level
 * down, up to {@link #MAX_CHILDREN} child sitemaps, and at most {@link #MAX_URLS} addresses are kept.
 *
 * @param locations the sitemaps read, each with its HTTP status (0: no answer)
 * @param urls      every {@code <url><loc>} read, in order, without duplicates
 */
public record Sitemap(Map<String, Integer> locations, List<String> urls) {

    /** The most child sitemaps of an index that are read. */
    public static final int MAX_CHILDREN = 20;
    /** The most addresses kept: the crawler opens far fewer pages anyway. */
    public static final int MAX_URLS = 5_000;

    private static final Pattern SITEMAP_LOC = Pattern.compile("<sitemap>\\s*<loc>\\s*([^<]+?)\\s*</loc>");
    private static final Pattern URL_LOC = Pattern.compile("<url>\\s*<loc>\\s*([^<]+?)\\s*</loc>");

    /**
     * Reads the sitemaps.
     *
     * @param http     the site's HTTP client
     * @param origin   the site's origin, e.g. {@code https://example.com}
     * @param fromRobots the sitemaps robots.txt names; {@code /sitemap.xml} when it names none
     * @return what was found; an empty sitemap when none answers
     */
    public static Sitemap load(APIRequestContext http, String origin, List<String> fromRobots) {
        List<String> roots = fromRobots.isEmpty() ? List.of(origin + "/sitemap.xml") : fromRobots;
        Map<String, Integer> locations = new LinkedHashMap<>();
        Set<String> urls = new LinkedHashSet<>();
        for (String root : roots) {
            Fetched index = fetch(http, root);
            locations.put(root, index.status());
            urls.addAll(locs(URL_LOC, index.xml()));
            List<String> children = locs(SITEMAP_LOC, index.xml());
            for (String child : children.subList(0, Math.min(children.size(), MAX_CHILDREN))) {
                if (urls.size() >= MAX_URLS) {
                    break;
                }
                Fetched fetched = fetch(http, child);
                locations.put(child, fetched.status());
                urls.addAll(locs(URL_LOC, fetched.xml()));
            }
        }
        return new Sitemap(Map.copyOf(locations), urls.stream().limit(MAX_URLS).toList());
    }

    /** @return true when at least one sitemap answered 200 */
    public boolean exists() {
        return locations.values().stream().anyMatch(status -> status == 200);
    }

    /**
     * One sitemap file as read.
     *
     * @param status the HTTP status, 0 when no answer came
     * @param xml    the body when it answered 200, otherwise empty
     */
    private record Fetched(int status, String xml) {
    }

    /**
     * GETs one sitemap file.
     *
     * @param http the site's HTTP client
     * @param url  the file's address
     * @return its status and content
     */
    private static Fetched fetch(APIRequestContext http, String url) {
        try {
            APIResponse response = http.get(url);
            try {
                return new Fetched(response.status(), response.ok() ? response.text() : "");
            } finally {
                response.dispose();
            }
        } catch (PlaywrightException e) {
            return new Fetched(0, "");
        }
    }

    /**
     * Reads the addresses of a sitemap's XML.
     *
     * @param pattern finds a {@code <loc>}; group 1 is the address
     * @param xml     the sitemap
     * @return the addresses, XML-unescaped, in order
     */
    static List<String> locs(Pattern pattern, String xml) {
        Matcher matcher = pattern.matcher(xml.replaceAll("<!\\[CDATA\\[|]]>", ""));
        List<String> urls = new ArrayList<>();
        while (matcher.find()) {
            urls.add(matcher.group(1).replace("&amp;", "&"));
        }
        return List.copyOf(urls);
    }

    /**
     * Reads the page addresses of a sitemap, for unit tests.
     *
     * @param xml a sitemap
     * @return its {@code <url><loc>}s
     */
    static List<String> pageUrls(String xml) {
        return locs(URL_LOC, xml);
    }

    /**
     * Reads the child sitemaps of an index, for unit tests.
     *
     * @param xml a sitemap index
     * @return its {@code <sitemap><loc>}s
     */
    static List<String> childSitemaps(String xml) {
        return locs(SITEMAP_LOC, xml);
    }
}
