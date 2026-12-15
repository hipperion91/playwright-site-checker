package qa.sitecheck.context;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import qa.sitecheck.config.TestConfig;

/**
 * Opens browser contexts the one safe way: every request passes the {@link RequestGuard}, service workers are off
 * (their requests would bypass it), {@code window.open} only records its URL, and the forms the browser lets go are
 * recorded.
 * Scenarios and the crawler both open their contexts here.
 */
public final class GuardedContexts {

    /** Desktop screen used by every scenario that is not {@code @mobile}. */
    public static final int DESKTOP_WIDTH = 1366;
    /** Desktop screen height. */
    public static final int DESKTOP_HEIGHT = 768;

    /**
     * Records the URLs the page asks to open in a new window, instead of opening them, and the forms the browser lets
     * go (it fires "submit" only after its own validation passed, and before any script of the page sees it).
     */
    private static final String RECORD_PAGE_ACTIONS = """
            window.__opened = [];
            window.open = (url) => { window.__opened.push(String(url)); return null; };
            window.__submitted = [];
            window.addEventListener('submit', e => window.__submitted.push(\
            e.target.getAttribute('action') || location.href), true);""";

    /** Only static methods: never instantiated. */
    private GuardedContexts() {
    }

    /**
     * Opens a guarded browser context in this thread's browser.
     *
     * @param guard  decides which requests may leave
     * @param mobile true to emulate the configured phone
     * @return the new context; the caller closes it
     */
    public static BrowserContext open(RequestGuard guard, boolean mobile) {
        TestConfig config = TestConfig.get();
        Browser.NewContextOptions options = new Browser.NewContextOptions()
                .setBaseURL(config.baseUrl())
                .setViewportSize(DESKTOP_WIDTH, DESKTOP_HEIGHT)
                .setServiceWorkers(ServiceWorkerPolicy.BLOCK);
        if (mobile) {
            config.mobileDevice().apply(options, config.browser());
        }
        BrowserContext context = BrowserSessions.browser().newContext(options);
        context.setDefaultTimeout(config.timeoutMs());
        context.setDefaultNavigationTimeout(config.navigationTimeoutMs());
        context.route("**/*", guard::handle);
        context.addInitScript(RECORD_PAGE_ACTIONS);
        return context;
    }
}
