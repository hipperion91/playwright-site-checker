package qa.sitecheck.steps;

import io.cucumber.java.en.Then;
import qa.sitecheck.context.BrowserSessions;
import qa.sitecheck.context.HttpCheck;
import qa.sitecheck.context.Problems;
import qa.sitecheck.context.RequestGuard;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.crawl.CrawledPage;
import qa.sitecheck.crawl.LinkKind;
import qa.sitecheck.crawl.PageLink;
import qa.sitecheck.crawl.SiteCrawl;
import qa.sitecheck.crawl.SiteCrawler;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/** Checks every link of every crawled page: where it leads, how it is written, and whether it says where it goes. */
public class LinkSteps {

    /** The most links to other addresses of the site that are requested besides the pages the crawl opened. */
    private static final int MAX_UNCRAWLED_TARGETS = 300;
    /** An address as RFC 5322 allows it in practice: local part, @, domain with a dot. */
    private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    /** A phone number: optional +, then digits with spaces, dashes, dots or brackets. */
    private static final Pattern PHONE = Pattern.compile("^\\+?[0-9 ()./-]+$");
    /** The fewest digits a phone number has: emergency numbers have 3. */
    private static final int MIN_PHONE_DIGITS = 3;

    private final TestContext context;

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public LinkSteps(TestContext context) {
        this.context = context;
    }

    /** Links to pages and files of the site lead to something that answers: the crawl's answer, or a HEAD/GET. */
    @Then("every link to the site leads to a working page")
    public void everyInternalLinkWorks() {
        SiteCrawl crawl = SiteCrawler.shared();
        Problems problems = new Problems("Broken links to the site");
        Map<String, Set<String>> targets = crawl.uniqueTargets(
                link -> link.kind() == LinkKind.PAGE || link.kind() == LinkKind.FILE);
        RequestGuard guard = context.guard();
        int requested = 0;
        for (Map.Entry<String, Set<String>> target : targets.entrySet()) {
            String url = target.getKey();
            String item = url + " (linked from " + sample(target.getValue()) + ")";
            Optional<CrawledPage> crawled = crawl.page(url);
            int status;
            String error;
            if (crawled.isPresent()) {
                status = crawled.get().status();
                error = crawled.get().error();
            } else if (guard.judge("GET", url) != RequestGuard.Verdict.ALLOW) {
                problems.warn(url + ": not requested, unsafePaths covers it");
                continue;
            } else if (requested++ >= MAX_UNCRAWLED_TARGETS) {
                problems.warn(url + ": not requested, more than " + MAX_UNCRAWLED_TARGETS + " links to check");
                continue;
            } else {
                HttpCheck check = HttpCheck.of(context.http(), url);
                status = check.status();
                error = check.error() == null ? "" : check.error();
            }
            if (problems.rateLimited(item, status)) {
                continue;
            }
            problems.check(item, () -> status >= 400 || status == 0
                    ? List.of("HTTP " + status + (error.isEmpty() ? "" : " " + error)) : List.of());
        }
        problems.assertNone(context);
    }

    /** {@code #id} links, on the same page or another crawled page, find an element with that id. */
    @Then("every link to a part of a page finds it")
    public void everyAnchorFindsItsTarget() {
        SiteCrawl crawl = SiteCrawler.shared();
        Problems problems = new Problems("Links to a part of a page that does not exist");
        crawl.allLinks()
                .filter(link -> link.kind() == LinkKind.SAME_PAGE_ANCHOR || link.kind() == LinkKind.PAGE)
                .filter(link -> isElementId(link.fragment()))
                .forEach(link -> {
                    String target = link.kind() == LinkKind.SAME_PAGE_ANCHOR ? link.sourcePage() : link.url();
                    crawl.page(target).filter(CrawledPage::isHtml).ifPresent(page -> problems.check(
                            CrawledPage.pathOf(link.sourcePage()) + " → " + link.rawHref(),
                            () -> page.hasTarget(decode(link.fragment())) ? List.of()
                                    : List.of("no element with id \"" + decode(link.fragment()) + "\" on "
                                    + page.path())));
                });
        problems.assertNone(context);
    }

    /** Empty hrefs and hrefs that cannot be parsed fail; {@code javascript:} links are a warning. */
    @Then("every link has a valid address")
    public void everyLinkHasAValidAddress() {
        Problems problems = new Problems("Links with an invalid address");
        SiteCrawl crawl = SiteCrawler.shared();
        for (CrawledPage page : crawl.htmlPages()) {
            problems.check(page.path(), () -> page.links().stream().filter(l -> l.kind() == LinkKind.INVALID)
                    .map(l -> "invalid href \"" + l.rawHref() + "\" (text \"" + l.text() + "\")").toList());
            page.links().stream().filter(l -> l.kind() == LinkKind.SCRIPT).forEach(l -> problems.warn(page.path()
                    + ": javascript: link \"" + l.text() + "\": use a <button> for actions"));
        }
        problems.assertNone(context);
    }

    /** A link without text, label or image alt is announced by screen readers as just "link". */
    @Then("every link has a name people can read")
    public void everyLinkHasAName() {
        Problems problems = new Problems("Links without a name");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            problems.check(page.path(), () -> page.links().stream().filter(l -> l.text().isBlank())
                    .map(l -> "link to " + l.rawHref() + " has no text, aria-label or image alt").distinct()
                    .toList());
        }
        problems.assertNone(context);
    }

    /** mailto: links hold a valid address, tel: links a phone number. */
    @Then("every email and phone link is well-formed")
    public void everyEmailAndPhoneLinkIsWellFormed() {
        Problems problems = new Problems("Malformed email and phone links");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            problems.check(page.path(), () -> {
                List<String> found = new ArrayList<>();
                for (PageLink link : page.links()) {
                    String value = decode(link.rawHref().replaceFirst("^(?i)(mailto|tel):", "").split("\\?")[0]);
                    if (link.kind() == LinkKind.EMAIL && !value.isEmpty()
                            && !List.of(value.split(",")).stream().map(String::trim).allMatch(EMAIL.asPredicate())) {
                        found.add("mailto: \"" + value + "\" is not an email address");
                    }
                    if (link.kind() == LinkKind.PHONE && !isPhoneNumber(value.trim())) {
                        found.add("tel: \"" + value + "\" is not a phone number");
                    }
                }
                return found.stream().distinct().toList();
            });
        }
        problems.assertNone(context);
    }

    /**
     * Links to other websites lead to a page. A missing page (404, 410), a server error or an address that does not
     * resolve fail; refusals of automated visitors (401, 403, 429, 999) and certificate problems are warnings.
     */
    @Then("links to other websites are not broken")
    public void externalLinksAreNotBroken() {
        SiteCrawl crawl = SiteCrawler.shared();
        Problems problems = new Problems("Broken links to other websites");
        List<Map.Entry<String, Set<String>>> targets = SiteCrawl.evenlySpread(
                List.copyOf(crawl.uniqueTargets(link -> link.kind() == LinkKind.EXTERNAL).entrySet()),
                context.config().maxExternalLinks());
        for (Map.Entry<String, Set<String>> target : targets) {
            String item = target.getKey() + " (linked from " + sample(target.getValue()) + ")";
            if (context.guard().judge("GET", target.getKey()) != RequestGuard.Verdict.ALLOW) {
                continue;
            }
            HttpCheck check = HttpCheck.of(BrowserSessions.externalHttp(), target.getKey());
            if (check.certificateProblem()) {
                problems.warn(item + ": TLS certificate problem: " + check.error());
                check = HttpCheck.of(BrowserSessions.externalHttpIgnoringTls(), target.getKey());
            }
            int status = check.status();
            if (status == 401 || status == 403 || status == 429 || status == 999) {
                problems.warn(item + ": HTTP " + status + ", the site refuses automated visitors: check by hand");
                problems.check(item, List::of);
                continue;
            }
            String error = check.error();
            problems.check(item, () -> status == 404 || status == 410 || status >= 500 || status == 0
                    ? List.of(status == 0 ? "no answer: " + error : "HTTP " + status) : List.of());
        }
        problems.assertNone(context);
    }

    /** A new tab opened without {@code noopener} could, in old browsers, redirect the page that opened it. */
    @Then("links opening a new tab are reported when they lack noopener")
    public void newTabLinksAreSafe() {
        Problems problems = new Problems("Links opening a new tab");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            problems.check(page.path(), List::of);
            page.links().stream()
                    .filter(l -> l.target().equalsIgnoreCase("_blank") && l.kind() == LinkKind.EXTERNAL)
                    .filter(l -> !l.rel().toLowerCase(Locale.ROOT).matches(".*\\bno(opener|referrer)\\b.*"))
                    .map(l -> page.path() + ": " + l.url() + " opens a new tab without rel=\"noopener\"")
                    .distinct().forEach(problems::warn);
        }
        problems.assertNone(context);
    }

    /**
     * Tells whether a tel: link holds a phone number.
     *
     * @param value the part after tel:
     * @return true for digits with the usual separators
     */
    private static boolean isPhoneNumber(String value) {
        return PHONE.matcher(value).matches() && value.chars().filter(Character::isDigit).count() >= MIN_PHONE_DIGITS;
    }

    /**
     * Tells an element id from a single-page app's route: {@code #/cart} and {@code #!/home} are routes.
     *
     * @param fragment the part after #
     * @return true when the fragment names an element
     */
    private static boolean isElementId(String fragment) {
        return fragment != null && !fragment.isEmpty() && !fragment.startsWith("/") && !fragment.startsWith("!")
                && !fragment.contains("=") && !fragment.startsWith(":~:");
    }

    /**
     * Decodes %xx escapes; leaves a malformed value as it is.
     *
     * @param value the value
     * @return the decoded value
     */
    private static String decode(String value) {
        try {
            return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    /**
     * Names up to three of the pages that hold a link.
     *
     * @param pages the paths of the pages
     * @return e.g. "/, /about and 4 more"
     */
    private static String sample(Set<String> pages) {
        List<String> first = pages.stream().limit(3).toList();
        return String.join(", ", first) + (pages.size() > 3 ? " and " + (pages.size() - 3) + " more" : "");
    }
}
