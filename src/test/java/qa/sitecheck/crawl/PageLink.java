package qa.sitecheck.crawl;

/**
 * One {@code <a href>} found on a crawled page.
 *
 * @param sourcePage the address of the page the link is on
 * @param url        absolute URL, fragment kept (needed for anchor checks); the raw href when it cannot be resolved
 * @param rawHref    the attribute exactly as written in the HTML
 * @param text       accessible text: aria-label, visible text, image alt or title
 * @param kind       what the link points to
 * @param target     the target attribute, or empty
 * @param rel        the rel attribute, or empty
 */
public record PageLink(String sourcePage, String url, String rawHref, String text, LinkKind kind,
                       String target, String rel) {

    /** @return the URL without {@code #fragment}: what is actually requested over HTTP */
    public String urlWithoutFragment() {
        int hash = url.indexOf('#');
        return hash < 0 ? url : url.substring(0, hash);
    }

    /** @return the {@code #fragment} without the hash, or empty */
    public String fragment() {
        int hash = url.indexOf('#');
        return hash < 0 || hash == url.length() - 1 ? "" : url.substring(hash + 1);
    }
}
