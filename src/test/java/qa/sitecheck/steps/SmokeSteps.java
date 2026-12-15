package qa.sitecheck.steps;

import com.microsoft.playwright.Response;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import qa.sitecheck.context.HttpCheck;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.crawl.SiteCrawler;

import static org.assertj.core.api.Assertions.assertThat;

/** A quick check that the site is up and its home page works: run it alone with the tag {@code @smoke}. */
public class SmokeSteps {

    private final TestContext context;
    private Response response;

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public SmokeSteps(TestContext context) {
        this.context = context;
    }

    /** The base URL answers over HTTP; for https sites the certificate is valid, or the request fails. */
    @Then("the site answers")
    public void theSiteAnswers() {
        HttpCheck check = HttpCheck.of(context.http(), context.config().baseUrl() + "/");
        context.attachText("Answer of the base URL", check.toString());
        assertThat(check.error()).as("error requesting %s (a certificate problem shows here)",
                context.config().baseUrl()).isNull();
        assertThat(check.status()).as("HTTP status of %s", context.config().baseUrl()).isBetween(200, 399);
    }

    /** Opens the base URL in the browser. */
    @When("I open the home page")
    public void iOpenTheHomePage() {
        response = context.visit(context.config().baseUrl() + "/");
        SiteCrawler.settle(context.page());
    }

    /** The browser got the page, with a title, and something to read. */
    @Then("the home page shows content")
    public void theHomePageShowsContent() {
        assertThat(response).as("answer of the home page").isNotNull();
        assertThat(response.status()).as("HTTP status of the home page").isBetween(200, 299);
        assertThat(context.page().title()).as("title of the home page").isNotBlank();
        String text = context.page().locator("body").innerText();
        assertThat(text.strip().length()).as("characters of visible text on the home page").isGreaterThan(20);
    }

    /** No script error, failed request or 4xx/5xx file of the site's own. */
    @Then("the page shows no errors of the site's own code")
    public void thePageShowsNoErrors() {
        context.attachText("Console and network errors", context.consoleErrors().report());
        assertThat(context.consoleErrors().firstPartyProblems()).as("errors of the site's own code").isEmpty();
    }
}
