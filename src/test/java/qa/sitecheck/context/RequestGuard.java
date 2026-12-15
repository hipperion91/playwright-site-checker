package qa.sitecheck.context;

import com.microsoft.playwright.Request;
import com.microsoft.playwright.Route;
import qa.sitecheck.config.TestConfig;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Pattern;

/**
 * Decides, for every request of a browser context, whether it may leave. The site may be in production, so by default
 * nothing that could change its data, contact a person or feed a tracker gets through. {@link #judge} holds the rules
 * and is pure, so {@code RequestGuardTest} covers them without a browser; {@link #handle} applies them and records
 * what was stopped.
 */
public final class RequestGuard {

    /** What happens to one request. */
    public enum Verdict {
        /** A read: a page, a file, a script. */
        ALLOW,
        /** POST, PUT, PATCH, DELETE...: could change data. Aborted unless {@code allowWrites}. */
        BLOCK_WRITE,
        /** A GET to a path that acts on a plain visit, e.g. {@code /logout} ({@code unsafePaths}). */
        BLOCK_UNSAFE_GET,
        /** An analytics or ad tracker: test runs never count as visits. */
        BLOCK_TRACKER,
        /** WhatsApp, Messenger, Telegram: opening one could start a conversation with a real person. */
        BLOCK_MESSAGING
    }

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");
    /** The common analytics, ad and session-recording services. Extend it for the site under test. */
    private static final Pattern TRACKERS = Pattern.compile(
            "^https?://([a-z0-9-]+\\.)*(google-analytics\\.com|googletagmanager\\.com|doubleclick\\.net"
                    + "|googleadservices\\.com|googlesyndication\\.com|analytics\\.google\\.com"
                    + "|connect\\.facebook\\.net|facebook\\.com/tr|clarity\\.ms|bat\\.bing\\.com|hotjar\\.com"
                    + "|hotjar\\.io|segment\\.io|segment\\.com|mixpanel\\.com|amplitude\\.com"
                    + "|heap(analytics)?\\.(io|com)"
                    + "|fullstory\\.com|mouseflow\\.com|analytics\\.tiktok\\.com|snap\\.licdn\\.com"
                    + "|ads\\.linkedin\\.com"
                    + "|plausible\\.io|matomo\\.cloud|newrelic\\.com|nr-data\\.net)([/?#:]|$)",
            Pattern.CASE_INSENSITIVE);
    /** Messaging apps: a link to one can open a chat with a real person. */
    private static final Pattern MESSAGING = Pattern.compile(
            "^https?://(wa\\.me|([a-z0-9-]+\\.)*whatsapp\\.com|m\\.me|([a-z0-9-]+\\.)*messenger\\.com"
                    + "|t\\.me)([/?#:]|$)",
            Pattern.CASE_INSENSITIVE);

    private final TestConfig config;
    private final boolean allowWrites;
    private final boolean blockTrackers;
    private final Pattern unsafePaths;
    private final List<String> blockedWrites = new CopyOnWriteArrayList<>();
    private final List<String> blockedOther = new CopyOnWriteArrayList<>();
    /** Every URL the guard aborted: the errors the page logs about them are the test's doing, not the site's. */
    private final Set<String> abortedUrls = ConcurrentHashMap.newKeySet();

    /**
     * A guard with the run's rules.
     *
     * @param config the run's configuration: the site, {@code allowWrites}, {@code blockTrackers}, {@code unsafePaths}
     */
    public RequestGuard(TestConfig config) {
        this(config, config.allowWrites(), config.blockTrackers(), config.unsafePaths());
    }

    /**
     * A guard with explicit rules, for unit tests.
     *
     * @param config        tells the site's host from others
     * @param allowWrites   true to let POST, PUT, PATCH and DELETE through
     * @param blockTrackers true to abort analytics and ad trackers
     * @param unsafePaths   paths of the site that act on a plain GET
     */
    RequestGuard(TestConfig config, boolean allowWrites, boolean blockTrackers, Pattern unsafePaths) {
        this.config = config;
        this.allowWrites = allowWrites;
        this.blockTrackers = blockTrackers;
        this.unsafePaths = unsafePaths;
    }

    /**
     * The rules. Pure: the same request always gets the same verdict, without a browser.
     *
     * @param method the HTTP method
     * @param url    the full URL
     * @return what happens to the request
     */
    public Verdict judge(String method, String url) {
        if (MESSAGING.matcher(url).find()) {
            return Verdict.BLOCK_MESSAGING;
        }
        if (blockTrackers && TRACKERS.matcher(url).find()) {
            return Verdict.BLOCK_TRACKER;
        }
        if (!allowWrites && !SAFE_METHODS.contains(method.toUpperCase(Locale.ROOT))) {
            return Verdict.BLOCK_WRITE;
        }
        if (isSite(url) && unsafePaths.matcher(pathAndQuery(url)).find()) {
            return Verdict.BLOCK_UNSAFE_GET;
        }
        return Verdict.ALLOW;
    }

    /**
     * Lets a request of the browser go or aborts it, and records what was aborted. Registered for every request of
     * every browser context, so nothing leaves without passing here.
     *
     * @param route the intercepted request
     */
    public void handle(Route route) {
        Request request = route.request();
        String url = request.url();
        Verdict verdict = judge(request.method(), url);
        if (verdict == Verdict.ALLOW) {
            route.resume();
            return;
        }
        String entry = request.method() + " " + url;
        if (verdict == Verdict.BLOCK_WRITE) {
            blockedWrites.add(entry);
        } else if (verdict != Verdict.BLOCK_TRACKER) {
            blockedOther.add(entry + "  (" + verdict + ")");
        }
        abortedUrls.add(url);
        route.abort();
    }

    /** @return the requests aborted because they could have changed data, as "METHOD url", in order */
    public List<String> blockedWrites() {
        return blockedWrites;
    }

    /** @return the other requests aborted, trackers aside: unsafe GETs and messaging apps */
    public List<String> blockedOther() {
        return blockedOther;
    }

    /**
     * Tells errors caused by the guard from errors of the site.
     *
     * @param url a URL the page asked for
     * @return true when the guard aborted it
     */
    public boolean aborted(String url) {
        return abortedUrls.contains(url);
    }

    /**
     * Tells the site's addresses from other sites'.
     *
     * @param url a full URL
     * @return true when its host is the site's; false when it cannot be parsed
     */
    private boolean isSite(String url) {
        try {
            return config.isSiteHost(URI.create(url).getHost());
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Reads the path and query of a URL.
     *
     * @param url a full URL
     * @return its raw path and query, or the whole URL when it cannot be parsed (judged strictly)
     */
    private static String pathAndQuery(String url) {
        try {
            URI uri = URI.create(url);
            return (uri.getRawPath() == null ? "" : uri.getRawPath())
                    + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery());
        } catch (IllegalArgumentException e) {
            return url;
        }
    }
}
