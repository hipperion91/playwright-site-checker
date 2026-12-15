package qa.sitecheck.steps;

import com.microsoft.playwright.PlaywrightException;
import io.cucumber.java.en.Then;
import qa.sitecheck.context.Problems;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.crawl.CrawledPage;
import qa.sitecheck.crawl.SiteCrawl;
import qa.sitecheck.crawl.SiteCrawler;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Pages on a phone ({@code @mobile} scenarios run on the configured {@code mobileDevice}). */
public class MobileSteps {

    /**
     * How far the page is wider than the screen, in CSS pixels, and the widest element that sticks out. One pixel of
     * rounding is allowed.
     */
    private static final String OVERFLOW = """
            () => {
              const width = document.documentElement.clientWidth;
              const over = document.documentElement.scrollWidth - width;
              if (over <= 1) return '';
              let widest = null, right = width;
              for (const e of document.body.querySelectorAll('*')) {
                const r = e.getBoundingClientRect();
                if (r.width > 0 && r.right > right + 1) { right = r.right; widest = e; }
              }
              const name = widest ? widest.tagName.toLowerCase() + (widest.id ? '#' + widest.id : '')
                + (widest.className && typeof widest.className === 'string'
                   ? '.' + widest.className.trim().split(/\\s+/).join('.') : '') : 'an element';
              return 'the page is ' + over + ' px wider than the screen (' + width + ' px), because of '
                + name.slice(0, 120);
            }""";

    private final TestContext context;

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public MobileSteps(TestContext context) {
        this.context = context;
    }

    /** Every page declares a viewport, or phones show it as a shrunk desktop page. */
    @Then("every page declares a mobile viewport")
    public void everyPageDeclaresAViewport() {
        Problems problems = new Problems("Pages without a viewport meta tag");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            problems.check(page.path(), () -> page.meta("viewport").filter(v -> v.contains("width")).isPresent()
                    ? List.of() : List.of("no <meta name=\"viewport\" content=\"width=device-width, ...\">"));
        }
        problems.assertNone(context);
    }

    /** A sample of the pages, opened on the phone, fits its screen: nothing makes the page scroll sideways. */
    @Then("a sample of pages fits the phone's screen")
    public void pagesFitThePhone() {
        assertThat(context.isMobile()).as("the scenario is tagged @mobile, so it runs on a phone").isTrue();
        List<CrawledPage> sample = SiteCrawl.evenlySpread(SiteCrawler.shared().htmlPages(),
                context.config().mobilePages());
        Problems problems = new Problems("Pages wider than the phone's screen ("
                + context.config().mobileDevice().label() + ")");
        for (CrawledPage page : sample) {
            problems.check(page.path(), () -> {
                context.visit(page.url());
                SiteCrawler.settle(context.page());
                List<String> found = new ArrayList<>();
                try {
                    String overflow = (String) context.page().evaluate(OVERFLOW);
                    if (!overflow.isEmpty()) {
                        found.add(overflow);
                    }
                } catch (PlaywrightException navigatedAway) {
                    // the page redirected itself: checked again next run
                }
                return found;
            });
        }
        problems.assertNone(context);
    }
}
