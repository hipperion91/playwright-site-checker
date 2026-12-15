package qa.sitecheck.context;

import com.microsoft.playwright.ConsoleMessage;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Response;
import qa.sitecheck.config.TestConfig;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Records console errors, uncaught page errors and failed responses of one page, split into:
 * <ul>
 *     <li>first-party problems: the site's own code and files (its domain and subdomains), which fail the check;</li>
 *     <li>other problems, reported but ignored: third-party services, and every error caused by a request the test
 *     itself aborted (the guard blocks writes and trackers).</li>
 * </ul>
 */
public final class ConsoleErrorCollector {

    private static final Pattern URL = Pattern.compile("https?://[^\\s)'\"]+");
    /** What a browser logs when a fetch is aborted, e.g. by the test's guard. */
    private static final Pattern ABORTED_FETCH = Pattern.compile(
            "Failed to fetch|NetworkError when attempting to fetch|Load failed|net::ERR_FAILED|Fetch API cannot load");
    /** How Chromium, Firefox and WebKit report a request they cancelled themselves, e.g. when leaving the page. */
    private static final Pattern CANCELLED = Pattern.compile("net::ERR_ABORTED|NS_BINDING_ABORTED|cancelled",
            Pattern.CASE_INSENSITIVE);

    /**
     * One error, as shown in the report.
     *
     * @param kind    where it came from: "console", "pageerror", "request failed" or "http 404"
     * @param message its first line
     * @param source  the script or URL it concerns, or empty when unknown
     */
    public record Problem(String kind, String message, String source) {
        /** @return "[kind] message  @ source", one line of the report */
        @Override
        public String toString() {
            return "[" + kind + "] " + message + (source.isBlank() ? "" : "  @ " + source);
        }
    }

    private final Predicate<String> abortedByTest;
    private final List<Problem> firstParty = new CopyOnWriteArrayList<>();
    private final List<Problem> ignored = new CopyOnWriteArrayList<>();

    /**
     * Use {@link #attach}, which also starts listening.
     *
     * @param abortedByTest tells whether the test's guard aborted a URL
     */
    private ConsoleErrorCollector(Predicate<String> abortedByTest) {
        this.abortedByTest = abortedByTest;
    }

    /**
     * Starts recording the errors of a page, from its first request on.
     *
     * @param page          the page
     * @param abortedByTest tells whether the test's guard aborted a URL
     * @return the collector, which keeps recording until the page closes
     */
    public static ConsoleErrorCollector attach(Page page, Predicate<String> abortedByTest) {
        ConsoleErrorCollector collector = new ConsoleErrorCollector(abortedByTest);
        page.onConsoleMessage(collector::onConsole);
        page.onPageError(error -> collector.add(new Problem("pageerror", firstLine(error), sourceOf(error)), error));
        page.onRequestFailed(request -> {
            // a request the browser cancelled (the page moved on before it finished) is not a failure of the site
            if (!abortedByTest.test(request.url()) && !CANCELLED.matcher(String.valueOf(request.failure())).find()) {
                collector.add(new Problem("request failed", request.method() + " " + request.url() + " "
                        + request.failure(), request.url()), "");
            }
        });
        page.onResponse(collector::onResponse);
        return collector;
    }

    /**
     * Records a console message of level "error"; other levels are not problems.
     *
     * @param message a console message of the page
     */
    private void onConsole(ConsoleMessage message) {
        if ("error".equals(message.type())) {
            add(new Problem("console", firstLine(message.text()), message.location()), message.text());
        }
    }

    /**
     * Records an answer with an error status (4xx or 5xx).
     *
     * @param response an answer to one of the page's requests
     */
    private void onResponse(Response response) {
        if (response.status() >= 400) {
            add(new Problem("http " + response.status(), response.request().method() + " " + response.url(),
                    response.url()), "");
        }
    }

    /**
     * Files a problem as first-party or ignored.
     *
     * @param problem  the problem
     * @param fullText the whole error text, with its stack, which can tell whose code it is
     */
    private void add(Problem problem, String fullText) {
        (isFirstParty(problem, fullText) ? firstParty : ignored).add(problem);
    }

    /**
     * Errors without a known source are counted as first-party: better a false alarm than a missed bug.
     *
     * @param problem  the problem
     * @param fullText the whole error text
     * @return true when the site's own code or files are to blame
     */
    private boolean isFirstParty(Problem problem, String fullText) {
        String source = problem.source() == null ? "" : problem.source().split("\\s")[0].replaceAll(":\\d+:\\d+$", "");
        if (abortedByTest.test(source) || (ABORTED_FETCH.matcher(fullText).find() && anyAborted(fullText))) {
            return false;
        }
        if (source.startsWith("chrome-error:") || source.startsWith("about:")) {
            // the error page of a frame that failed to load, e.g. an embedded video that refuses to be framed
            return false;
        }
        if (!source.startsWith("http")) {
            // No location: judge by the first URL the message names
            Matcher named = URL.matcher(fullText);
            if (!named.find()) {
                return true;
            }
            source = named.group();
        }
        try {
            return TestConfig.get().isFirstParty(URI.create(source).getHost());
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    /**
     * Tells whether an aborted fetch is one the guard caused: any URL the message names was aborted by the test, or it
     * names none (a tracker's own script logging that its hit did not go out).
     *
     * @param fullText the whole error text
     * @return true when the guard is the likely cause
     */
    private boolean anyAborted(String fullText) {
        Matcher urls = URL.matcher(fullText);
        boolean named = false;
        while (urls.find()) {
            named = true;
            if (abortedByTest.test(urls.group())) {
                return true;
            }
        }
        return !named;
    }

    /** @return the errors of the site's own code and files, in order */
    public List<Problem> firstPartyProblems() {
        return List.copyOf(firstParty);
    }

    /** @return the problems that do not count against the site: third-party or caused by the test */
    public List<Problem> ignoredProblems() {
        return List.copyOf(ignored);
    }

    /** Forgets everything recorded so far, e.g. before the next page. */
    public void clear() {
        firstParty.clear();
        ignored.clear();
    }

    /** @return both lists, one problem per line, as attached to a failed scenario */
    public String report() {
        StringBuilder sb = new StringBuilder("First-party (" + firstParty.size() + "):\n");
        firstParty.forEach(p -> sb.append("  ").append(p).append('\n'));
        sb.append("\nThird-party or caused by the test's guard, ignored (").append(ignored.size()).append("):\n");
        ignored.forEach(p -> sb.append("  ").append(p).append('\n'));
        return sb.toString();
    }

    /**
     * Keeps a message short in the report.
     *
     * @param text a message, possibly null
     * @return its first line, or empty
     */
    private static String firstLine(String text) {
        return text == null ? "" : text.lines().findFirst().orElse("");
    }

    /**
     * Uncaught errors carry a stack trace; the first script URL in a stack frame tells whose code threw.
     * The message line is skipped, because it can hold unrelated links.
     *
     * @param error the error with its stack, possibly null
     * @return the URL of the script that threw, or empty
     */
    private static String sourceOf(String error) {
        if (error == null) {
            return "";
        }
        return error.lines()
                .filter(line -> line.trim().startsWith("at ") || line.contains("@http"))
                .map(URL::matcher)
                .filter(Matcher::find)
                .map(Matcher::group)
                .findFirst()
                .orElse("");
    }
}
