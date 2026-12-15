package qa.sitecheck.config;

import com.microsoft.playwright.Browser;

import java.util.Arrays;
import java.util.Locale;

/**
 * The phone that {@code @mobile} scenarios emulate (config key {@code mobileDevice}). Playwright for Java has no
 * built-in device list: the values match Playwright's device descriptors.
 */
public enum MobileDevice {

    /** 390x664 viewport, 3x pixel ratio, touch, Safari on iOS. Most faithful on WebKit. */
    IPHONE13("iPhone 13", 390, 664, 390, 844, 3,
            "Mozilla/5.0 (iPhone; CPU iPhone OS 15_0 like Mac OS X) AppleWebKit/605.1.15 "
                    + "(KHTML, like Gecko) Version/15.0 Mobile/15E148 Safari/604.1"),

    /** 412x839 viewport, 2.625x pixel ratio, touch, Chrome on Android. Most faithful on Chromium. */
    PIXEL7("Pixel 7", 412, 839, 412, 915, 2.625,
            "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/140.0.0.0 Mobile Safari/537.36");

    private final String label;
    private final int viewportWidth;
    private final int viewportHeight;
    private final int screenWidth;
    private final int screenHeight;
    private final double scaleFactor;
    private final String userAgent;

    /**
     * Copies one of Playwright's device descriptors.
     *
     * @param label          the name shown in reports
     * @param viewportWidth  CSS pixels the page can use, across
     * @param viewportHeight CSS pixels the page can use, down (the screen minus the browser's bars)
     * @param screenWidth    the whole screen, across
     * @param screenHeight   the whole screen, down
     * @param scaleFactor    device pixels per CSS pixel
     * @param userAgent      the phone browser's user agent, which the site may look at
     */
    MobileDevice(String label, int viewportWidth, int viewportHeight, int screenWidth, int screenHeight,
                 double scaleFactor, String userAgent) {
        this.label = label;
        this.viewportWidth = viewportWidth;
        this.viewportHeight = viewportHeight;
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.scaleFactor = scaleFactor;
        this.userAgent = userAgent;
    }

    /** @return the name shown in reports, e.g. "iPhone 13" */
    public String label() {
        return label;
    }

    /**
     * Turns a browser context into this phone: screen, pixel ratio, touch and user agent.
     *
     * @param options the context options to change
     * @param browser the engine in use: Firefox cannot emulate a mobile browser, so it gets a narrow touch screen
     * @return the same options, for chaining
     */
    public Browser.NewContextOptions apply(Browser.NewContextOptions options, BrowserName browser) {
        options.setViewportSize(viewportWidth, viewportHeight)
                .setScreenSize(screenWidth, screenHeight)
                .setDeviceScaleFactor(scaleFactor)
                .setHasTouch(true)
                .setUserAgent(userAgent);
        // Firefox does not support isMobile: there the test runs as a narrow touch screen.
        if (browser != BrowserName.FIREFOX) {
            options.setIsMobile(true);
        }
        return options;
    }

    /**
     * Reads a device name from the configuration, ignoring case and surrounding spaces.
     *
     * @param value the configured name, e.g. {@code iphone13}
     * @return the matching device
     * @throws IllegalArgumentException when the name is unknown; the message lists the valid ones
     */
    public static MobileDevice from(String value) {
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown mobile device '" + value + "', expected one of "
                    + Arrays.toString(values()).toLowerCase(Locale.ROOT), e);
        }
    }
}
