package qa.sitecheck.context;

import com.microsoft.playwright.APIRequest;
import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;
import qa.sitecheck.config.TestConfig;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * One Playwright instance per worker thread, reused by every scenario that thread runs.
 * <p>
 * Playwright objects must not be shared between threads, and launching a browser for every scenario
 * would be slow. Cucumber runs each scenario entirely on one thread, so a thread-local session is safe.
 * The browser and the HTTP clients are created only when a scenario first needs them: scenarios that
 * only make HTTP requests never start a browser.
 */
public final class BrowserSessions {

    /** Identifies test traffic in the site's logs. */
    public static final String SITE_USER_AGENT = "Mozilla/5.0 (compatible; site-checker; +automated read-only tests)";
    /** Some external sites refuse unknown clients; external links are checked as a browser would. */
    private static final String BROWSER_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Safari/537.36";

    private static final TestConfig CONFIG = TestConfig.get();
    private static final List<Session> ALL = new CopyOnWriteArrayList<>();
    private static final ThreadLocal<Session> CURRENT = ThreadLocal.withInitial(() -> {
        Session session = new Session();
        ALL.add(session);
        return session;
    });
    private static volatile String browserVersion;

    static {
        Runtime.getRuntime().addShutdownHook(new Thread(() -> ALL.forEach(Session::close), "close-playwright"));
    }

    /** Only static methods: never instantiated. */
    private BrowserSessions() {
    }

    /** @return the browser chosen with {@code -Dbrowser=...} for this thread, launched on first use */
    public static Browser browser() {
        Session session = CURRENT.get();
        if (session.browser == null) {
            session.browser = CONFIG.browser().type(session.playwright()).launch(new BrowserType.LaunchOptions()
                    .setHeadless(CONFIG.headless())
                    .setSlowMo(CONFIG.slowMoMs()));
            browserVersion = session.browser.version();
        }
        return session.browser;
    }

    /** @return the version of the browser launched in this run, or empty when no scenario needed a browser */
    public static String browserVersion() {
        return browserVersion == null ? "" : browserVersion;
    }

    /** @return this thread's HTTP client for the site under test: relative URLs resolve against the base URL */
    public static APIRequestContext siteHttp() {
        Session session = CURRENT.get();
        if (session.siteHttp == null) {
            session.siteHttp = session.newHttp(new APIRequest.NewContextOptions()
                    .setBaseURL(CONFIG.baseUrl())
                    .setUserAgent(SITE_USER_AGENT));
        }
        return session.siteHttp;
    }

    /** @return this thread's HTTP client for other websites, presenting itself as a desktop browser */
    public static APIRequestContext externalHttp() {
        Session session = CURRENT.get();
        if (session.externalHttp == null) {
            session.externalHttp = session.newHttp(new APIRequest.NewContextOptions()
                    .setUserAgent(BROWSER_USER_AGENT));
        }
        return session.externalHttp;
    }

    /**
     * Like {@link #externalHttp()}, but accepts misconfigured TLS certificates, so that a bad certificate is reported
     * on its own instead of hiding whether the page exists.
     *
     * @return this thread's lenient HTTP client for other websites
     */
    public static APIRequestContext externalHttpIgnoringTls() {
        Session session = CURRENT.get();
        if (session.externalHttpIgnoringTls == null) {
            session.externalHttpIgnoringTls = session.newHttp(new APIRequest.NewContextOptions()
                    .setUserAgent(BROWSER_USER_AGENT)
                    .setIgnoreHTTPSErrors(true));
        }
        return session.externalHttpIgnoringTls;
    }

    /** The Playwright objects of one worker thread; each is created when first asked for. */
    private static final class Session {
        private Playwright playwright;
        private Browser browser;
        private APIRequestContext siteHttp;
        private APIRequestContext externalHttp;
        private APIRequestContext externalHttpIgnoringTls;

        /** @return this thread's Playwright driver, started on first use */
        private Playwright playwright() {
            if (playwright == null) {
                playwright = Playwright.create();
            }
            return playwright;
        }

        /**
         * Creates an HTTP client with the run's navigation timeout.
         *
         * @param options the client's user agent, base URL and TLS settings
         * @return a new client, closed with the Playwright instance
         */
        private APIRequestContext newHttp(APIRequest.NewContextOptions options) {
            return playwright().request().newContext(options.setTimeout(CONFIG.navigationTimeoutMs()));
        }

        /** Stops the driver at the end of the run; a failure then is ignored, the process ends with the JVM. */
        private void close() {
            try {
                if (playwright != null) {
                    playwright.close();
                }
            } catch (RuntimeException ignored) {
                // the JVM is exiting; the driver process ends with it
            }
        }
    }
}
