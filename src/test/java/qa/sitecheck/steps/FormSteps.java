package qa.sitecheck.steps;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.PlaywrightException;
import io.cucumber.java.en.Then;
import qa.sitecheck.context.Problems;
import qa.sitecheck.context.RequestGuard;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.crawl.SiteCrawl;
import qa.sitecheck.crawl.SiteCrawler;
import qa.sitecheck.crawl.SiteForm;

import java.util.List;
import java.util.function.Predicate;

/**
 * Negative form checks: a form with wrong or missing input must not be sent. The browser fires "submit" only after its
 * own validation passed; a form that went anyway shows as a write the safety guard stopped, or a new address.
 * <p>
 * With {@code allowWrites=false} (the default) nothing a form sends reaches the server, even when a check fails.
 */
public class FormSteps {

    /** How long a form gets to show that it went: a write request, or a new page. */
    private static final double SUBMIT_WAIT_MS = 2_000;
    /** Submit controls of a form, in the order a visitor would find them. */
    private static final String SUBMIT_BUTTONS = "button[type=submit], button:not([type]), input[type=submit], "
            + "input[type=image]";
    /**
     * Fills a form. Mode "empty" clears every field; mode "bad-email" fills every field with a valid value, except
     * the email fields, which get "not-an-email".
     */
    private static final String FILL = """
            (form, mode) => {
              const set = (f, v) => { f.value = v; f.dispatchEvent(new Event('input', {bubbles: true}));
                                      f.dispatchEvent(new Event('change', {bubbles: true})); };
              const samples = {email: 'not-an-email', tel: '+1 555 0100', url: 'https://example.com',
                number: '1', date: '2030-01-15', 'datetime-local': '2030-01-15T10:00', time: '10:00',
                month: '2030-01', week: '2030-W03', password: 'Qa-test-123!', color: '#336699', range: '1'};
              for (const f of form.elements) {
                const type = (f.type || '').toLowerCase();
                if (f.disabled || f.readOnly
                    || ['hidden', 'submit', 'button', 'reset', 'image', 'file'].includes(type)) continue;
                if (mode === 'empty') {
                  if (type === 'checkbox' || type === 'radio') f.checked = false;
                  else if (f.tagName === 'SELECT') {
                    const blank = [...f.options].findIndex(o => o.value === '');
                    if (blank >= 0) f.selectedIndex = blank;
                  } else set(f, '');
                } else if (type === 'checkbox') {
                  if (f.required) f.checked = true;
                } else if (type === 'radio') {
                  const group = form.querySelector(`input[type=radio][name="${f.name}"]:checked`);
                  if (f.required && !group) f.checked = true;
                } else if (f.tagName === 'SELECT') {
                  const valid = [...f.options].findIndex(o => o.value !== '' && !o.disabled);
                  if (valid >= 0) f.selectedIndex = valid;
                } else if (type === 'number' && f.min) {
                  set(f, f.min);
                } else {
                  set(f, samples[type] || 'QA test');
                }
              }
            }""";

    private final TestContext context;

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public FormSteps(TestContext context) {
        this.context = context;
    }

    /** Forms with required fields, sent empty, stay on the page. */
    @Then("a form with its required fields empty is not sent")
    public void requiredFieldsStopAnEmptyForm() {
        checkForms("Forms sent with their required fields empty", SiteForm::required, "empty");
    }

    /** Forms with an email field, sent with "not-an-email" in it, stay on the page. */
    @Then("a form with an invalid email address is not sent")
    public void invalidEmailIsRejected() {
        checkForms("Forms sent with an invalid email address", SiteForm::email, "bad-email");
    }

    /**
     * Fills and submits every form the rule selects, up to {@code maxForms}, and fails for each one that went.
     *
     * @param what     the title of the report
     * @param selected which forms are checked
     * @param mode     how the form is filled: "empty" or "bad-email"
     */
    private void checkForms(String what, Predicate<SiteForm> selected, String mode) {
        Problems problems = new Problems(what);
        List<SiteForm> forms = SiteForm.distinct(SiteCrawler.shared().htmlPages()).stream().filter(selected)
                .filter(this::safeToSubmit).toList();
        if (forms.isEmpty()) {
            problems.warn("No form on the crawled pages has such fields: nothing to check");
        }
        for (SiteForm form : SiteCrawl.evenlySpread(forms, context.config().maxForms())) {
            problems.check(form.toString(), () -> submits(form, mode)
                    ? List.of("was sent (" + (form.noValidate() ? "novalidate: the browser does not check it"
                    : "the browser's validation let it go") + ")") : List.of());
        }
        problems.assertNone(context);
    }

    /**
     * Leaves out forms whose address the guard would stop for another reason than "it writes": they would look
     * rejected while their input was never checked.
     *
     * @param form the form
     * @return true when submitting can only end in a write blocked by the guard, or a page the guard allows
     */
    private boolean safeToSubmit(SiteForm form) {
        RequestGuard.Verdict verdict = context.guard().judge(form.method(), form.action());
        return verdict == RequestGuard.Verdict.ALLOW || verdict == RequestGuard.Verdict.BLOCK_WRITE;
    }

    /**
     * Opens the form's page, fills it and presses its submit button.
     *
     * @param form the form
     * @param mode how to fill it
     * @return true when the form went: a write was attempted, the page changed, or the browser fired "submit"
     */
    private boolean submits(SiteForm form, String mode) {
        context.visit(form.pageUrl());
        SiteCrawler.settle(context.page());
        Page page = context.page();
        Locator element = page.locator("form").nth(form.index());
        element.evaluate(FILL, mode);
        int writesBefore = context.guard().blockedWrites().size();
        String urlBefore = withoutFragment(page.url());
        Locator button = element.locator(SUBMIT_BUTTONS).first();
        try {
            button.click(new Locator.ClickOptions().setTimeout(SUBMIT_WAIT_MS));
        } catch (PlaywrightException hiddenOrCovered) {
            // no visible button: submit as pressing Enter would, with the browser's validation
            element.evaluate("form => form.requestSubmit()");
        }
        try {
            page.waitForCondition(() -> context.guard().blockedWrites().size() > writesBefore
                            || !withoutFragment(page.url()).equals(urlBefore)
                            || !form.noValidate() && submitEventFired(page),
                    new Page.WaitForConditionOptions().setTimeout(SUBMIT_WAIT_MS));
            return true;
        } catch (PlaywrightException stayed) {
            return false;
        }
    }

    /**
     * Tells whether the browser let a form go since the page loaded.
     *
     * @param page the page
     * @return true when a "submit" event fired; false while the page navigates
     */
    private boolean submitEventFired(Page page) {
        try {
            return !context.submittedForms().isEmpty();
        } catch (PlaywrightException navigating) {
            return false;
        }
    }

    /**
     * Drops the #fragment: a form that only changes it did not go anywhere.
     *
     * @param url the address
     * @return the address without fragment
     */
    private static String withoutFragment(String url) {
        int hash = url.indexOf('#');
        return hash < 0 ? url : url.substring(0, hash);
    }
}
