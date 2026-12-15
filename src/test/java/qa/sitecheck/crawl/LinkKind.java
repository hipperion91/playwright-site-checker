package qa.sitecheck.crawl;

import java.net.URI;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** What a hyperlink points to, which decides how it is checked. */
public enum LinkKind {
    /** A page of the site under test. */
    PAGE,
    /** A file of the site: PDF, image, archive, document. */
    FILE,
    /** {@code #id} on the same page. */
    SAME_PAGE_ANCHOR,
    /** A tel: link. */
    PHONE,
    /** A mailto: link. */
    EMAIL,
    /** WhatsApp, Messenger, Telegram: never requested by the tests. */
    MESSAGING,
    /** Another website. */
    EXTERNAL,
    /** {@code javascript:} links: work only with scripts, and screen readers do not announce them as buttons. */
    SCRIPT,
    /** An empty href, or one that cannot be parsed. */
    INVALID,
    /** sms:, data:, ftp:, an app's own scheme... */
    OTHER;

    /** Extensions of files a browser downloads or shows as such, instead of an HTML page. */
    public static final Pattern FILE_EXTENSION = Pattern.compile(
            "\\.(pdf|jpe?g|png|gif|webp|avif|svg|ico|bmp|tiff?|mp[34]|webm|ogg|wav|mov|avi|zip|rar|7z|gz|tar"
                    + "|docx?|xlsx?|pptx?|odt|ods|csv|txt|xml|json|rss|atom|css|js|mjs|map|woff2?|ttf|otf|eot"
                    + "|exe|dmg|apk|msi|iso)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern MESSAGING_HOST = Pattern.compile(
            "^(wa\\.me|([a-z0-9-]+\\.)*whatsapp\\.com|m\\.me|([a-z0-9-]+\\.)*messenger\\.com|t\\.me)$");

    /**
     * Classifies a link.
     *
     * @param rawHref    the href exactly as written in the HTML
     * @param absolute   the href resolved against the page, or null when it cannot be resolved
     * @param isSiteHost tells the site's host from others
     * @return what the link points to
     */
    public static LinkKind of(String rawHref, URI absolute, Predicate<String> isSiteHost) {
        String href = rawHref.trim().toLowerCase(Locale.ROOT);
        if (href.isEmpty()) {
            return INVALID;
        }
        if (href.startsWith("#")) {
            return SAME_PAGE_ANCHOR;
        }
        if (href.startsWith("tel:")) {
            return PHONE;
        }
        if (href.startsWith("mailto:")) {
            return EMAIL;
        }
        if (href.startsWith("javascript:")) {
            return SCRIPT;
        }
        if (absolute == null || absolute.getScheme() == null) {
            return INVALID;
        }
        if (!absolute.getScheme().toLowerCase(Locale.ROOT).startsWith("http")) {
            return OTHER;
        }
        if (absolute.getHost() == null) {
            return INVALID;
        }
        String host = absolute.getHost().toLowerCase(Locale.ROOT);
        if (MESSAGING_HOST.matcher(host).matches()) {
            return MESSAGING;
        }
        if (!isSiteHost.test(host)) {
            return EXTERNAL;
        }
        String path = absolute.getPath() == null ? "" : absolute.getPath();
        return FILE_EXTENSION.matcher(path).find() ? FILE : PAGE;
    }
}
