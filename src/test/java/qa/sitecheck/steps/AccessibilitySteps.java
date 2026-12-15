package qa.sitecheck.steps;

import io.cucumber.java.en.Then;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import qa.sitecheck.context.Problems;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.crawl.CrawledPage;
import qa.sitecheck.crawl.SiteCrawler;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Basic accessibility checks on the rendered page of every crawled page. They catch the most common faults; they do
 * not replace an audit with a screen reader or a tool such as axe.
 */
public class AccessibilitySteps {

    /** Buttons people press; their name comes from text, a label or a value. */
    private static final String BUTTONS = "button, [role=button], input[type=submit], input[type=button], "
            + "input[type=reset], input[type=image]";
    /** Form fields that need a label. */
    private static final String FIELDS = "input:not([type=hidden]):not([type=submit]):not([type=button])"
            + ":not([type=reset]):not([type=image]), select, textarea";
    /** Attributes that point to an element by id: a duplicate id breaks them. */
    private static final List<String> ID_REFERENCES = List.of("for", "aria-labelledby", "aria-describedby",
            "aria-controls");

    private final TestContext context;

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public AccessibilitySteps(TestContext context) {
        this.context = context;
    }

    /** Every image has an alt attribute: a description, or alt="" for decoration. */
    @Then("every image has a text alternative")
    public void everyImageHasAlt() {
        check("Images without a text alternative", document -> document.select("img:not([alt])").stream()
                .filter(img -> !"presentation".equals(img.attr("role")) && !"none".equals(img.attr("role")))
                .filter(img -> !"true".equals(img.attr("aria-hidden")))
                .map(img -> "<img src=\"" + img.attr("src") + "\"> has no alt attribute").toList());
    }

    /** A button without text or label is announced as just "button". */
    @Then("every button has a name people can read")
    public void everyButtonHasAName() {
        check("Buttons without a name", document -> document.select(BUTTONS).stream()
                .filter(button -> !isHidden(button) && accessibleName(button).isEmpty())
                .map(button -> describe(button) + " has no text, aria-label or title").toList());
    }

    /** Every visible form field has a label, aria-label or aria-labelledby; a placeholder alone is a warning. */
    @Then("every form field has a label")
    public void everyFieldHasALabel() {
        Problems problems = new Problems("Form fields without a label");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            Document document = page.document();
            problems.check(page.path(), () -> {
                List<String> found = new ArrayList<>();
                for (Element field : document.select(FIELDS)) {
                    if (isHidden(field) || hasLabel(document, field)) {
                        continue;
                    }
                    if (!field.attr("placeholder").isBlank()) {
                        problems.warn(page.path() + ": " + describe(field) + " is labelled only by its placeholder");
                    } else {
                        found.add(describe(field) + " has no label");
                    }
                }
                return found.stream().distinct().toList();
            });
        }
        problems.assertNone(context);
    }

    /** An id used twice breaks the labels and ARIA references that point to it; other duplicates are warnings. */
    @Then("element ids are unique on every page")
    public void idsAreUnique() {
        Problems problems = new Problems("Duplicate element ids");
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            Document document = page.document();
            Map<String, Long> counts = document.select("[id]").stream()
                    .collect(Collectors.groupingBy(Element::id, Collectors.counting()));
            Set<String> referenced = new HashSet<>();
            for (String attribute : ID_REFERENCES) {
                document.select("[" + attribute + "]")
                        .forEach(e -> referenced.addAll(List.of(e.attr(attribute).trim().split("\\s+"))));
            }
            problems.check(page.path(), () -> counts.entrySet().stream()
                    .filter(e -> e.getValue() > 1 && referenced.contains(e.getKey()))
                    .map(e -> "id \"" + e.getKey() + "\" is used " + e.getValue() + " times, and a label or ARIA "
                            + "attribute points to it").sorted().toList());
            counts.entrySet().stream().filter(e -> e.getValue() > 1 && !referenced.contains(e.getKey()))
                    .forEach(e -> problems.warn(page.path() + ": id \"" + e.getKey() + "\" is used " + e.getValue()
                            + " times"));
        }
        problems.assertNone(context);
    }

    /**
     * Runs one rule on the DOM of every crawled page and fails with everything it found.
     *
     * @param what the title of the report
     * @param rule returns the problems of one page
     */
    private void check(String what, Function<Document, List<String>> rule) {
        Problems problems = new Problems(what);
        for (CrawledPage page : SiteCrawler.shared().htmlPages()) {
            problems.check(page.path(), () -> rule.apply(page.document()).stream().distinct().toList());
        }
        problems.assertNone(context);
    }

    /**
     * Tells whether a field has a label of its own.
     *
     * @param document the page
     * @param field    the field
     * @return true for a label[for], a wrapping label, aria-label, aria-labelledby or title
     */
    private static boolean hasLabel(Document document, Element field) {
        if (!field.attr("aria-label").isBlank() || !field.attr("aria-labelledby").isBlank()
                || !field.attr("title").isBlank()) {
            return true;
        }
        if (!field.id().isEmpty() && document.select("label[for]").stream()
                .anyMatch(label -> label.attr("for").equals(field.id()) && !label.text().isBlank())) {
            return true;
        }
        Element wrapping = field.closest("label");
        return wrapping != null && !wrapping.text().isBlank();
    }

    /**
     * Reads a button's name, roughly as a screen reader does.
     *
     * @param button the button
     * @return its name, or empty
     */
    private static String accessibleName(Element button) {
        for (String attribute : List.of("aria-label", "aria-labelledby", "title")) {
            if (!button.attr(attribute).isBlank()) {
                return button.attr(attribute);
            }
        }
        if (button.tagName().equals("input")) {
            return button.attr("type").equals("image") ? button.attr("alt").trim() : button.attr("value").trim();
        }
        String text = button.text().trim();
        if (!text.isEmpty()) {
            return text;
        }
        return button.select("img[alt], svg[aria-label], [aria-label]").stream()
                .map(e -> e.hasAttr("alt") ? e.attr("alt") : e.attr("aria-label"))
                .filter(name -> !name.isBlank()).findFirst().orElse("");
    }

    /**
     * Tells whether an element is hidden from everyone, as far as the HTML says: CSS is not evaluated.
     *
     * @param element the element
     * @return true when it or a parent is hidden or aria-hidden
     */
    private static boolean isHidden(Element element) {
        for (Element e = element; e != null; e = e.parent()) {
            if (e.hasAttr("hidden") || "true".equals(e.attr("aria-hidden")) || e.attr("style").replace(" ", "")
                    .contains("display:none")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Describes an element for the report.
     *
     * @param element the element
     * @return e.g. {@code <input type="email" name="newsletter">}
     */
    private static String describe(Element element) {
        StringBuilder text = new StringBuilder("<").append(element.tagName());
        for (String attribute : List.of("type", "name", "id", "class")) {
            if (element.hasAttr(attribute)) {
                String value = element.attr(attribute);
                text.append(' ').append(attribute).append("=\"")
                        .append(value.length() > 40 ? value.substring(0, 40) + "…" : value).append('"');
            }
        }
        return text.append('>').toString();
    }
}
