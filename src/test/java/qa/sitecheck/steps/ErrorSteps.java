package qa.sitecheck.steps;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.Response;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import qa.sitecheck.context.RequestGuard;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.crawl.SiteCrawler;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Negative checks: what the site does with addresses that do not exist or make no sense. */
public class ErrorSteps {

    /** Signs that an error page shows the server's insides: stack traces, SQL errors, debug pages. */
    private static final List<Pattern> INTERNALS = List.of(
            Pattern.compile("Traceback \\(most recent call last\\)"),
            Pattern.compile("\\bat (java|javax|jdk|org\\.springframework|sun)\\.[\\w.$]+\\("),
            Pattern.compile("(Fatal error|Parse error|Warning)</b>:? .{0,200} on line <b>\\d+"),
            Pattern.compile("You have an error in your SQL syntax|SQLSTATE\\[|ORA-\\d{5}|PG::\\w+Error"),
            Pattern.compile("Whoops! There was an error|Laravel|Werkzeug Debugger|Django Version:"),
            Pattern.compile("Server Error in '/' Application|ASP\\.NET is configured to show verbose error"),
            Pattern.compile("System\\.\\w+Exception|NullReferenceException|NullPointerException"));
    /** The most characters of an answer kept for the report. */
    private static final int KEEP = 100_000;

    private final TestContext context;
    private Response pageResponse;
    private String requested;
    private int status;
    private String body = "";

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public ErrorSteps(TestContext context) {
        this.context = context;
    }

    /** Opens, in the browser, an address of the site that cannot exist. */
    @When("I open a page that does not exist")
    public void iOpenAMissingPage() {
        requested = context.config().baseUrl() + "/qa-sitecheck-missing-page-" + System.nanoTime();
        pageResponse = context.visit(requested);
        SiteCrawler.settle(context.page());
    }

    /** A page that does not exist answers 404 or 410: a 200 ("soft 404") makes search engines index error pages. */
    @Then("the site answers that the page was not found")
    public void theSiteAnswersNotFound() {
        assertThat(pageResponse).as("answer to %s", requested).isNotNull();
        assertThat(pageResponse.status()).as("HTTP status of %s (a 200 is a \"soft 404\")", requested)
                .isIn(404, 410);
    }

    /** The error page has a title, some text, and a link back into the site. */
    @Then("the error page helps the visitor on")
    public void theErrorPageHelps() {
        Document document = Jsoup.parse(context.page().content(), context.page().url());
        assertThat(document.title()).as("title of the error page").isNotBlank();
        assertThat(document.body().text()).as("text of the error page").isNotBlank();
        assertThat(document.select("a[href]").stream().map(a -> a.absUrl("href"))
                .map(ErrorSteps::hostOf).filter(Objects::nonNull)
                .anyMatch(host -> context.config().isSiteHost(host)))
                .as("the error page links back into the site").isTrue();
    }

    /**
     * Requests a path of the site over HTTP, exactly as written.
     *
     * @param path the path, starting with /
     */
    @When("I request the address {string}")
    public void iRequestTheAddress(String path) {
        request(context.config().origin() + path);
    }

    /**
     * Requests a path made of one long name.
     *
     * @param length how many characters the path has
     */
    @When("I request an address with a path of {int} characters")
    public void iRequestALongAddress(int length) {
        request(context.config().origin() + "/" + "a".repeat(length - 1));
    }

    /** A malformed address is the visitor's mistake: a 4xx, a redirect or a page, but never a server error. */
    @Then("the site does not answer with a server error")
    public void noServerError() {
        assertThat(status).as("HTTP status of %s (0: the connection broke)", abbreviated()).isBetween(1, 499);
    }

    /**
     * The answer does not hold some text, e.g. the first line of /etc/passwd.
     *
     * @param text the text that must not appear
     */
    @Then("the answer does not contain {string}")
    public void theAnswerDoesNotContain(String text) {
        assertThat(body).as("answer to %s", abbreviated()).doesNotContain(text);
    }

    /** No stack trace, SQL error or framework debug page in the answer. */
    @Then("the answer reveals nothing of the server's insides")
    public void theAnswerRevealsNoInternals() {
        for (Pattern internals : INTERNALS) {
            assertThat(internals.matcher(body).find())
                    .as("answer to %s shows server internals (matches %s)", abbreviated(), internals).isFalse();
        }
    }

    /**
     * Makes one GET request and keeps its status and the start of its body.
     *
     * @param url the absolute address
     */
    private void request(String url) {
        requested = url;
        assertThat(context.guard().judge("GET", url)).as("the safety guard allows GET %s", abbreviated())
                .isEqualTo(RequestGuard.Verdict.ALLOW);
        try {
            APIResponse response = context.http().get(url);
            try {
                status = response.status();
                String text = response.text();
                body = text.length() > KEEP ? text.substring(0, KEEP) : text;
            } finally {
                response.dispose();
            }
        } catch (PlaywrightException e) {
            status = 0;
            body = "";
            context.attachText("Request failed", String.valueOf(e.getMessage()));
        }
        context.attachText("Answer to " + abbreviated(), "HTTP " + status + "\n\n"
                + body.substring(0, Math.min(body.length(), 2_000)));
    }

    /**
     * Reads the host of a link.
     *
     * @param url an absolute URL
     * @return its host, or null for a URL without one or one that cannot be parsed
     */
    private static String hostOf(String url) {
        try {
            return URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** @return the requested address, shortened for reports */
    private String abbreviated() {
        return requested.length() > 120 ? requested.substring(0, 120) + "… (" + requested.length() + " chars)"
                : requested;
    }
}
