package qa.sitecheck.steps;

import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.RequestOptions;
import io.cucumber.java.en.Then;
import org.jsoup.Jsoup;
import qa.sitecheck.context.Problems;
import qa.sitecheck.context.RequestGuard;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.crawl.CrawledPage;
import qa.sitecheck.crawl.SiteCrawl;
import qa.sitecheck.crawl.SiteCrawler;
import qa.sitecheck.crawl.SiteForm;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Basic, read-only security checks: HTTPS, response headers, reflected input, files that should not be public. */
public class SecuritySteps {

    /**
     * Text that becomes an element if a page writes it into its HTML without escaping it. The element is inert: an
     * SVG with an attribute that only this test looks for.
     */
    static final String MARKER = "\"'><svg data-qa-xss=1>";
    /** Headers browsers use to protect visitors; their absence is a warning. */
    private static final Map<String, String> SECURITY_HEADERS = Map.of(
            "strict-transport-security", "tells browsers to use HTTPS only",
            "content-security-policy", "limits where scripts may come from",
            "x-content-type-options", "stops browsers guessing file types (nosniff)",
            "referrer-policy", "limits what other sites learn of the visitor's address");
    /** A version number in the Server or X-Powered-By header, e.g. "nginx/1.18.0" or "PHP/7.4.3". */
    private static final Pattern VERSION = Pattern.compile("\\d+\\.\\d+");

    private final TestContext context;

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public SecuritySteps(TestContext context) {
        this.context = context;
    }

    /** For an https site, the http:// address answers with a redirect to https. */
    @Then("the plain http address redirects to https")
    public void httpRedirectsToHttps() {
        String secure = context.config().origin();
        if (!secure.startsWith("https://")) {
            context.attachText("Not checked", "The base URL is not https: " + secure);
            return;
        }
        String plain = "http://" + secure.substring("https://".length()) + "/";
        APIResponse response;
        try {
            response = context.http().get(plain, RequestOptions.create().setMaxRedirects(0));
        } catch (PlaywrightException e) {
            context.attachText("http:// does not answer", "Port 80 is closed, which is safe: "
                    + e.getMessage().lines().findFirst().orElse(""));
            return;
        }
        try {
            String location = response.headers().getOrDefault("location", "");
            context.attachText("Answer to " + plain, "HTTP " + response.status() + "\nLocation: " + location);
            assertThat(response.status()).as("HTTP status of %s", plain).isIn(301, 302, 303, 307, 308);
            assertThat(location).as("redirect target of %s", plain).startsWith("https://");
        } finally {
            response.dispose();
        }
    }

    /** Missing security headers, insecure cookies and server versions on the home page are reported as warnings. */
    @Then("the home page's security headers are reported")
    public void securityHeadersAreReported() {
        Optional<CrawledPage> home = SiteCrawler.shared().page(context.config().baseUrl() + "/");
        assertThat(home).as("the home page in the crawl").isPresent();
        Map<String, String> headers = home.get().headers();
        context.attachText("Response headers of the home page", String.join("\n",
                headers.entrySet().stream().map(e -> e.getKey() + ": " + e.getValue()).sorted().toList()));
        Problems problems = new Problems("Security headers of the home page");
        problems.check("/", List::of);
        SECURITY_HEADERS.forEach((name, purpose) -> {
            if (!headers.containsKey(name)) {
                problems.warn("no " + name + " header: it " + purpose);
            }
        });
        boolean frameAncestors = headers.getOrDefault("content-security-policy", "").contains("frame-ancestors");
        if (!headers.containsKey("x-frame-options") && !frameAncestors) {
            problems.warn("neither X-Frame-Options nor CSP frame-ancestors: other sites may frame the page "
                    + "(clickjacking)");
        }
        for (String name : List.of("server", "x-powered-by", "x-aspnet-version")) {
            if (VERSION.matcher(headers.getOrDefault(name, "")).find()) {
                problems.warn(name + ": " + headers.get(name) + " tells attackers the exact software version");
            }
        }
        if (context.config().origin().startsWith("https://")) {
            for (String cookie : headers.getOrDefault("set-cookie", "").split("\n")) {
                String lower = cookie.toLowerCase(Locale.ROOT);
                if (!cookie.isBlank() && !lower.contains("; secure")) {
                    problems.warn("cookie " + cookie.split("=")[0] + " lacks the Secure flag");
                }
            }
        }
        problems.assertNone(context);
    }

    /**
     * Text sent in the address (search boxes and other GET forms, and a {@code q} parameter) is shown back escaped,
     * never as HTML: otherwise anyone can make a link that runs scripts on the site (reflected XSS).
     */
    @Then("text sent to the site is never shown back as HTML")
    public void inputIsNotReflectedAsHtml() {
        SiteCrawl crawl = SiteCrawler.shared();
        Set<String> urls = new LinkedHashSet<>();
        String encoded = URLEncoder.encode(MARKER, StandardCharsets.UTF_8);
        urls.add(context.config().baseUrl() + "/?q=" + encoded);
        List<SiteForm> forms = SiteForm.distinct(crawl.htmlPages()).stream().filter(SiteForm::isGet)
                .filter(form -> !form.fields().isEmpty()).toList();
        for (SiteForm form : SiteCrawl.evenlySpread(forms, context.config().maxForms())) {
            List<String> pairs = new ArrayList<>();
            form.fields().forEach(name -> pairs.add(URLEncoder.encode(name, StandardCharsets.UTF_8) + "=" + encoded));
            String action = form.action().replaceFirst("[?#].*$", "");
            urls.add(action + "?" + String.join("&", pairs));
        }
        Problems problems = new Problems("Input shown back as HTML (reflected XSS)");
        for (String url : urls) {
            if (context.guard().judge("GET", url) != RequestGuard.Verdict.ALLOW) {
                continue;
            }
            problems.check(url, () -> {
                APIResponse response = context.http().get(url);
                try {
                    if (problems.rateLimited(url, response.status())
                            || !response.headers().getOrDefault("content-type", "").contains("html")) {
                        return List.of();
                    }
                    return Jsoup.parse(response.text()).select("[data-qa-xss]").isEmpty() ? List.of()
                            : List.of("the page shows the input as HTML: a link to this address can run scripts");
                } finally {
                    response.dispose();
                }
            });
        }
        problems.assertNone(context);
    }

    /**
     * A file that should never be public is not served. A page that answers 200 for any address (single-page apps do)
     * is fine: only the file's own content counts.
     *
     * @param path      the file's path
     * @param signature a regular expression the file's content matches
     */
    @Then("the file {string} is not exposed, which would show {string}")
    public void theFileIsNotExposed(String path, String signature) {
        String url = context.config().origin() + path;
        APIResponse response = context.http().get(url, RequestOptions.create().setMaxRedirects(0));
        try {
            String body = response.status() == 200 ? response.text() : "";
            context.attachText("Answer to " + path, "HTTP " + response.status() + "\n\n"
                    + body.substring(0, Math.min(body.length(), 500)));
            assertThat(Pattern.compile(signature, Pattern.MULTILINE).matcher(body).find())
                    .as("%s is served with its content (HTTP %d)", url, response.status()).isFalse();
        } finally {
            response.dispose();
        }
    }
}
