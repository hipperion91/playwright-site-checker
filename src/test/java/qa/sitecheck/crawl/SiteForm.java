package qa.sitecheck.crawl;

import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A form found on a crawled page. The same form on many pages (a search box in the header) counts once: forms are
 * told apart by action, method and field names.
 *
 * @param pageUrl    the page the form was first found on
 * @param index      its position among the page's forms, from 0
 * @param action     its absolute action URL (the page itself when the form names none)
 * @param method     GET or POST, upper case
 * @param fields     the names of its fields a visitor types into, in order
 * @param required   true when a field is required
 * @param email      true when a field is of type email
 * @param noValidate true when the form turns the browser's validation off
 */
public record SiteForm(String pageUrl, int index, String action, String method, List<String> fields,
                       boolean required, boolean email, boolean noValidate) {

    /** Fields a visitor types text into. */
    public static final String TEXT_FIELDS = "input:not([type]), input[type=text], input[type=search], "
            + "input[type=email], input[type=url], input[type=tel], textarea";

    /**
     * Lists the distinct forms of the crawled pages, in crawl order.
     *
     * @param pages the crawled HTML pages
     * @return each form once, with the first page it was found on
     */
    public static List<SiteForm> distinct(List<CrawledPage> pages) {
        Map<String, SiteForm> forms = new LinkedHashMap<>();
        for (CrawledPage page : pages) {
            Elements found = page.document().select("form");
            for (int i = 0; i < found.size(); i++) {
                SiteForm form = of(page.finalUrl(), i, found.get(i));
                forms.putIfAbsent(form.action() + " " + form.method() + " " + form.fields(), form);
            }
        }
        return List.copyOf(forms.values());
    }

    /**
     * Reads one form.
     *
     * @param pageUrl the page's address
     * @param index   the form's position on the page
     * @param form    the form element
     * @return the form
     */
    static SiteForm of(String pageUrl, int index, Element form) {
        String action = form.hasAttr("action") && !form.attr("action").isBlank() ? form.absUrl("action") : pageUrl;
        String method = form.attr("method").isBlank() ? "GET" : form.attr("method").trim().toUpperCase(Locale.ROOT);
        List<String> fields = new ArrayList<>();
        for (Element field : form.select("input[name], select[name], textarea[name]")) {
            if (!field.attr("type").equalsIgnoreCase("hidden")) {
                fields.add(field.attr("name"));
            }
        }
        boolean required = !form.select("[required], [aria-required=true]").isEmpty();
        boolean email = !form.select("input[type=email]").isEmpty();
        return new SiteForm(pageUrl, index, action.isEmpty() ? pageUrl : action, method, List.copyOf(fields),
                required, email, form.hasAttr("novalidate"));
    }

    /** @return true for a form that only reads (search, filters) */
    public boolean isGet() {
        return method.equals("GET");
    }

    /** @return a short description for reports, e.g. "POST /contact (name, email, message) on /contact" */
    @Override
    public String toString() {
        return method + " " + CrawledPage.pathOf(action) + " " + fields + " on " + CrawledPage.pathOf(pageUrl);
    }
}
