package qa.sitecheck.crawl;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A page the crawler opened in the browser, with everything the checks need, so most of them never open it again.
 *
 * @param url            the address that was opened
 * @param finalUrl       the address after redirects
 * @param status         the HTTP status of the main document; 0 when the page did not load
 * @param contentType    the Content-Type header of the main document, or empty
 * @param headers        the response headers of the main document, lower-case names
 * @param loadMs         milliseconds until the load event
 * @param document       the DOM once the page's scripts ran, or null when the page is not HTML or did not load
 * @param links          every hyperlink of the page, in order
 * @param errors         errors of the site's own code and files, in the console or the network
 * @param brokenImages   images that finished loading without a picture
 * @param insecureLoads  http:// files an https page loaded (mixed content)
 * @param error          why the page did not load, or empty
 */
public record CrawledPage(String url, String finalUrl, int status, String contentType, Map<String, String> headers,
                          long loadMs, Document document, List<PageLink> links, List<String> errors,
                          List<String> brokenImages, List<String> insecureLoads, String error) {

    /** @return the page's path plus query, e.g. {@code /search?q=x} */
    public String path() {
        return pathOf(url);
    }

    /**
     * Reduces an absolute URL to its path and query.
     *
     * @param url the URL
     * @return path plus query, or the URL itself when it cannot be parsed
     */
    public static String pathOf(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
            return path + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        } catch (IllegalArgumentException e) {
            return url;
        }
    }

    /** @return true when the page is HTML and was parsed */
    public boolean isHtml() {
        return document != null;
    }

    /** @return true for a 2xx answer */
    public boolean ok() {
        return status >= 200 && status < 300;
    }

    /** @return the page's title, trimmed */
    public String title() {
        return document.title().trim();
    }

    /** @return the {@code lang} attribute of the {@code <html>} element, or empty */
    public String lang() {
        Element html = document.selectFirst("html");
        return html == null ? "" : html.attr("lang").trim();
    }

    /** @return the text of each H1, in order */
    public List<String> headings() {
        return document.select("h1").eachText();
    }

    /**
     * Reads a meta tag.
     *
     * @param name its {@code name} or {@code property}, e.g. {@code description} or {@code og:title}
     * @return its content, trimmed, if the page has it
     */
    public Optional<String> meta(String name) {
        return Optional.ofNullable(document.selectFirst("meta[name=" + name + "], meta[property=" + name + "]"))
                .map(meta -> meta.attr("content").trim());
    }

    /** @return true when a robots meta tag asks search engines not to index the page */
    public boolean isNoIndex() {
        return meta("robots").map(c -> c.contains("noindex")).orElse(false)
                || headers.getOrDefault("x-robots-tag", "").contains("noindex");
    }

    /** @return the canonical link's absolute href, if there is one */
    public Optional<String> canonical() {
        return Optional.ofNullable(document.selectFirst("link[rel=canonical]")).map(link -> link.absUrl("href"));
    }

    /**
     * Tells whether a #fragment would find its target on this page.
     *
     * @param id the fragment, without the hash
     * @return true when an element has this id, or an anchor this name
     */
    public boolean hasTarget(String id) {
        if (document == null) {
            return false;
        }
        if (id.equals("top") || document.getElementById(id) != null) {
            // "#top" scrolls to the top in every browser, as the HTML standard says
            return true;
        }
        return document.select("a[name]").stream().anyMatch(a -> a.attr("name").equals(id));
    }
}
