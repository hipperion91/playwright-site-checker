package qa.sitecheck.steps;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import qa.sitecheck.context.Problems;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.crawl.CrawledPage;
import qa.sitecheck.crawl.SiteCrawl;
import qa.sitecheck.crawl.SiteCrawler;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks every page the crawl opened: status, title, language, images, errors, mixed content, speed. */
public class PageSteps {

    private final TestContext context;

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public PageSteps(TestContext context) {
        this.context = context;
    }

    /** Crawls the site once per run (later scenarios reuse it) and attaches what the crawl found. */
    @Given("the site has been crawled")
    public void theSiteHasBeenCrawled() {
        SiteCrawl crawl = SiteCrawler.shared();
        context.attachText("Crawl summary", crawl.summary());
        context.attachText("Pages opened", crawl.pages().stream()
                .map(p -> "HTTP " + p.status() + "  " + p.loadMs() + " ms  " + p.path()
                        + (p.error().isEmpty() ? "" : "  (" + p.error() + ")"))
                .collect(Collectors.joining("\n")));
        assertThat(crawl.htmlPages()).as("HTML pages that answered 2xx: the start page at least").isNotEmpty();
    }

    /** Every page opened, linked from the site or listed in its sitemap, answers without an error. */
    @Then("every page answers without an error")
    public void everyPageAnswersWithoutAnError() {
        Problems problems = new Problems("Pages that answer with an error");
        for (CrawledPage page : SiteCrawler.shared().pages()) {
            if (problems.rateLimited(page.path(), page.status())) {
                continue;
            }
            problems.check(page.path(), () -> page.status() >= 400 || page.status() == 0
                    ? List.of("HTTP " + page.status() + (page.error().isEmpty() ? "" : " " + page.error()))
                    : List.of());
        }
        problems.assertNone(context);
    }

    /** Every page has a title for the browser tab and search results, and tells which language it is in. */
    @Then("every page has a title and declares its language")
    public void everyPageHasATitleAndALanguage() {
        Problems problems = new Problems("Pages without a title or a language");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            problems.check(page.path(), () -> {
                List<String> found = new ArrayList<>();
                if (page.title().isEmpty()) {
                    found.add("no <title>");
                }
                if (page.lang().isEmpty()) {
                    found.add("no lang attribute on <html>");
                }
                return found;
            });
        }
        problems.assertNone(context);
    }

    /** Images that finished loading without a picture: a wrong address, a deleted file, a blocked host. */
    @Then("every image on every page loads")
    public void everyImageLoads() {
        Problems problems = new Problems("Broken images");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            problems.check(page.path(), () -> page.brokenImages().stream().map(src -> "broken image " + src).toList());
        }
        problems.assertNone(context);
    }

    /** Script errors, failed requests and 4xx/5xx answers of the site's own files, seen in the browser. */
    @Then("no page shows errors of the site's own code")
    public void noPageShowsErrors() {
        Problems problems = new Problems("Console and network errors of the site");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            // mixed content has its own scenario: not reported twice
            problems.check(page.path(), () -> page.errors().stream().filter(e -> !e.contains("Mixed Content:"))
                    .toList());
        }
        problems.assertNone(context);
    }

    /** An https page that loads http:// files is "mixed content": browsers block or flag it. */
    @Then("no secure page loads insecure content")
    public void noMixedContent() {
        Problems problems = new Problems("Mixed content (http:// files on https pages)");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            problems.check(page.path(), () -> page.insecureLoads().stream().map(url -> "loads " + url).toList());
        }
        problems.assertNone(context);
    }

    /** Slow pages and pages sharing a title are worth a look, but are not failures. */
    @Then("slow pages and duplicate titles are reported")
    public void slowPagesAndDuplicateTitlesAreReported() {
        Problems problems = new Problems("Speed and titles");
        long limit = context.config().slowPageMs();
        SiteCrawl crawl = SiteCrawler.shared();
        for (CrawledPage page : crawl.htmlPages()) {
            problems.check(page.path(), List::of);
            if (page.loadMs() > limit) {
                problems.warn(page.path() + ": loaded in " + page.loadMs() + " ms (slowPageMs is " + limit + ")");
            }
        }
        Map<String, List<String>> byTitle = crawl.htmlPages().stream().filter(p -> !p.title().isEmpty())
                .collect(Collectors.groupingBy(CrawledPage::title, Collectors.mapping(CrawledPage::path,
                        Collectors.toList())));
        byTitle.forEach((title, paths) -> {
            if (paths.size() > 1) {
                problems.warn("title \"" + title + "\" is shared by " + paths.size() + " pages: " + paths);
            }
        });
        problems.assertNone(context);
    }
}
