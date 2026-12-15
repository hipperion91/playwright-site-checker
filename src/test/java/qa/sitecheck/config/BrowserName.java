package qa.sitecheck.config;

import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Playwright;

import java.util.Arrays;
import java.util.Locale;

/**
 * The browser engines a run can use (config key {@code browser}). Written in lower case in the configuration, the
 * reports and CI, as Playwright names them.
 */
public enum BrowserName {
    /** Chrome's engine: the reference browser. */
    CHROMIUM,
    /** Gecko, as in Firefox. */
    FIREFOX,
    /** Safari's engine; also the one the iPhone scenarios run on. */
    WEBKIT;

    /**
     * Picks this engine's launcher from a Playwright instance.
     *
     * @param playwright the worker thread's Playwright instance
     * @return the launcher of this engine, from which the browser is started
     */
    public BrowserType type(Playwright playwright) {
        return switch (this) {
            case CHROMIUM -> playwright.chromium();
            case FIREFOX -> playwright.firefox();
            case WEBKIT -> playwright.webkit();
        };
    }

    /**
     * Reads a browser name from the configuration, ignoring case and surrounding spaces.
     *
     * @param value the configured name, e.g. {@code firefox}
     * @return the matching browser
     * @throws IllegalArgumentException when the name is unknown; the message lists the valid ones
     */
    public static BrowserName from(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown browser '" + value + "', expected one of "
                    + Arrays.toString(values()).toLowerCase(Locale.ROOT), e);
        }
    }

    /** @return the name in lower case, as in the configuration and the report labels */
    @Override
    public String toString() {
        return name().toLowerCase(Locale.ROOT);
    }
}
