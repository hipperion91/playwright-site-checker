package qa.sitecheck.context;

import com.microsoft.playwright.PlaywrightException;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Collects every problem found while checking many items (pages, links), so one scenario reports all of
 * them at once instead of stopping at the first. Warnings are reported too, but never fail.
 * <pre>{@code
 * Problems problems = new Problems("Pages without a title");
 * for (Page p : pages) {
 *     problems.check(p.path(), () -> p.title().isBlank() ? List.of("no title") : List.of());
 * }
 * problems.assertNone(context);
 * }</pre>
 */
public final class Problems {

    private final String what;
    private final List<String> problems = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private int checked;
    private int notVerified;

    /**
     * Starts an empty list.
     *
     * @param what what is being checked, the title of the report and of the failure, e.g. "Broken links"
     */
    public Problems(String what) {
        this.what = what;
    }

    /**
     * Checks one item: every message the rule returns is a problem, reported as "item: message". So is a request that
     * gets no answer: it does not stop the other items from being checked.
     *
     * @param item the item's name in the report, e.g. its path
     * @param rule returns the item's problems, or none
     */
    public void check(String item, Supplier<List<String>> rule) {
        checked++;
        try {
            rule.get().forEach(problem -> problems.add(item + ": " + problem));
        } catch (PlaywrightException e) {
            problems.add(item + ": " + firstLines(e.getMessage()));
        }
    }

    /**
     * Checks one item with assertions: the first failing one is the item's problem.
     *
     * @param item       the item's name in the report
     * @param assertions the assertions about the item
     */
    public void checkAssertions(String item, Runnable assertions) {
        check(item, () -> {
            try {
                assertions.run();
                return List.of();
            } catch (AssertionError | RuntimeException e) {
                return List.of(firstLines(e.getMessage()));
            }
        });
    }

    /**
     * Notes something worth a look that is not a failure; it is attached to the report.
     *
     * @param warning the text of the warning
     */
    public void warn(String warning) {
        warnings.add(warning);
    }

    /**
     * Treats a 429 (too many requests) as "not verified": a warning, not a problem of the page. {@link #assertNone}
     * still fails when most items ended this way, because then nothing was really checked.
     *
     * @param item   the item's name in the report
     * @param status the HTTP status the item got
     * @return true when the site answered 429 and the item should be skipped
     */
    public boolean rateLimited(String item, int status) {
        if (status != 429) {
            return false;
        }
        notVerified++;
        warn(item + ": not verified, the site answered 429 (too many requests)");
        return true;
    }

    /**
     * Attaches the summary and the warnings, then fails with the full list when anything was found.
     *
     * @param context the scenario, to attach the summary to
     * @throws AssertionError when an item had a problem, or more than half could not be verified
     */
    public void assertNone(TestContext context) {
        context.attachText(what + ": " + checked + " checked, " + problems.size() + " problem(s)",
                problems.isEmpty() ? "none" : String.join("\n", problems));
        if (!warnings.isEmpty()) {
            context.attachText(what + ": " + warnings.size() + " warning(s), not failures",
                    String.join("\n", warnings));
        }
        assertThat(problems).as("%s (%d checked)", what, checked).isEmpty();
        assertThat(notVerified).as("%s: items not verified because the site is rate-limiting this address, of %d; "
                + "retry in a few minutes", what, checked).isLessThanOrEqualTo(checked / 2);
    }

    /**
     * Playwright assertion messages span many lines (call log included): keep the essential ones.
     *
     * @param message a failure message, possibly null
     * @return its first four non-blank lines, joined with " | "
     */
    private static String firstLines(String message) {
        if (message == null) {
            return "(no message)";
        }
        return message.lines().map(String::strip).filter(line -> !line.isEmpty()).limit(4)
                .reduce((a, b) -> a + " | " + b).orElse(message);
    }
}
