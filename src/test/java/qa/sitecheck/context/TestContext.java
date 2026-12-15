package qa.sitecheck.context;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.Tracing;
import io.cucumber.java.Scenario;
import qa.sitecheck.config.TestConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Everything one scenario shares between its step classes. PicoContainer creates a new instance for every scenario
 * and injects it into each step class that asks for it.
 * <p>
 * The browser page is opened lazily, the first time a step needs it, through {@link GuardedContexts}: every request
 * passes the {@link RequestGuard}, so by default nothing that could change the site's data leaves the browser. A
 * {@code @mobile} scenario runs on the configured phone. Scenarios that only make HTTP requests never start a browser.
 */
public class TestContext {

    private static final TestConfig CONFIG = TestConfig.get();
    private static final Path TRACES_DIR = Path.of("target", "traces");

    private Scenario scenario;
    private Collection<String> tags = Set.of();
    private BrowserContext browserContext;
    private Page page;
    private ConsoleErrorCollector consoleErrors;
    private RequestGuard guard;

    /**
     * Called before every scenario.
     *
     * @param scenario the scenario that starts
     */
    public void start(Scenario scenario) {
        this.scenario = scenario;
        this.tags = scenario.getSourceTagNames();
        this.guard = new RequestGuard(CONFIG);
    }

    /** @return the run's configuration */
    public TestConfig config() {
        return CONFIG;
    }

    /** @return the browser page of this scenario, opened on first use */
    public Page page() {
        if (page == null) {
            openPage();
        }
        return page;
    }

    /** @return the console and network errors of the scenario's page, opened on first use */
    public ConsoleErrorCollector consoleErrors() {
        page();
        return consoleErrors;
    }

    /** @return the scenario's request guard: what it aborted */
    public RequestGuard guard() {
        return guard;
    }

    /** @return the HTTP client for the site, for checks that need no browser */
    public APIRequestContext http() {
        return BrowserSessions.siteHttp();
    }

    /**
     * Opens an address of the site in the scenario's page.
     *
     * @param url an absolute URL, or a path resolved against the base URL
     * @return the answer of the main document, or null when the browser got none (same-document navigation)
     */
    public Response visit(String url) {
        return page().navigate(url.startsWith("http") ? url : CONFIG.origin() + url);
    }

    /** @return the {@code action} of every form the browser let go since the page loaded */
    @SuppressWarnings("unchecked") // evaluate() returns Object; the script returns an array of strings
    public List<String> submittedForms() {
        return (List<String>) page().evaluate("window.__submitted || []");
    }

    /** @return true for a {@code @mobile} scenario, which runs on the configured phone */
    public boolean isMobile() {
        return tags.contains("@mobile");
    }

    /** Opens the scenario's browser context and page, guarded, traced and watched. */
    private void openPage() {
        browserContext = GuardedContexts.open(guard, isMobile());
        browserContext.tracing().start(new Tracing.StartOptions()
                .setTitle(scenario.getName())
                .setScreenshots(true)
                .setSnapshots(true));
        page = browserContext.newPage();
        consoleErrors = ConsoleErrorCollector.attach(page, guard::aborted);
    }

    /**
     * Called after every scenario: on failure attaches a screenshot, the trace and the console log. Always closes the
     * browser context, so the next scenario starts clean.
     */
    public void finish() {
        if (browserContext == null) {
            return;
        }
        try {
            if (scenario.isFailed()) {
                attachFailureArtifacts();
            } else {
                browserContext.tracing().stop();
            }
        } finally {
            browserContext.close();
            browserContext = null;
            page = null;
        }
    }

    /** Attaches what explains a failure: screenshot, trace, console errors and what the guard stopped. */
    private void attachFailureArtifacts() {
        if (page != null && !page.isClosed()) {
            try {
                scenario.attach(page.screenshot(new Page.ScreenshotOptions().setFullPage(true)), "image/png",
                        "Screenshot");
            } catch (RuntimeException e) {
                attachText("Screenshot failed", String.valueOf(e.getMessage()));
            }
        }
        Path trace = TRACES_DIR.resolve(fileName() + ".zip");
        browserContext.tracing().stop(new Tracing.StopOptions().setPath(trace));
        try {
            scenario.attach(Files.readAllBytes(trace), "application/zip",
                    "Playwright trace (open with show-trace or trace.playwright.dev)");
        } catch (IOException e) {
            attachText("Trace not attached", e.toString());
        }
        if (consoleErrors != null) {
            attachText("Console and network errors", consoleErrors.report());
        }
        attachList("Writes blocked by the safety guard", guard.blockedWrites());
        attachList("Other requests blocked by the safety guard", guard.blockedOther());
    }

    /**
     * Attaches a list, one entry per line; an empty list is left out of the report.
     *
     * @param name  the attachment's title
     * @param lines the entries
     */
    private void attachList(String name, List<String> lines) {
        if (!lines.isEmpty()) {
            attachText(name, String.join("\n", lines));
        }
    }

    /**
     * Attaches a text to the scenario's report.
     *
     * @param name the attachment's title
     * @param text its content
     */
    public void attachText(String name, String text) {
        scenario.attach(text.getBytes(StandardCharsets.UTF_8), "text/plain", name);
    }

    /** @return a file name for the scenario's trace, unique and safe on every file system */
    private String fileName() {
        String safe = scenario.getName().replaceAll("[^A-Za-z0-9._-]+", "_");
        if (safe.length() > 120) {
            safe = safe.substring(0, 120);
        }
        return safe + "-" + CONFIG.browser() + "-" + System.nanoTime();
    }
}
