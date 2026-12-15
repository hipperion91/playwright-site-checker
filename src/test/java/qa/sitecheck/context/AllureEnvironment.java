package qa.sitecheck.context;

import io.qameta.allure.Allure;
import qa.sitecheck.config.TestConfig;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;

/**
 * Writes the "Environment" widget and the failure categories of the Allure report, and marks every scenario with the
 * browser it ran in, so that the results of several browsers can be merged into one report.
 */
public final class AllureEnvironment {

    private static final String CATEGORIES = """
            [
              {"name": "Site defects (a check failed)", "matchedStatuses": ["failed"]},
              {"name": "Timeouts (page or element did not show up)", "matchedStatuses": ["broken"],
               "messageRegex": ".*(Timeout|TimeoutError).*"},
              {"name": "Broken tests (infrastructure or test code)", "matchedStatuses": ["broken"]}
            ]
            """;

    /** Only static methods: never instantiated. */
    private AllureEnvironment() {
    }

    /**
     * Called at the start of every scenario: the browser (and, for {@code @mobile} scenarios, the phone) becomes the
     * top-level suite and a parameter, so the same scenario run in two browsers stays two tests in a merged report.
     *
     * @param config the run's configuration, which names the browser and the phone
     * @param tags   the scenario's tags, e.g. {@code @mobile}
     */
    public static void labelScenario(TestConfig config, Collection<String> tags) {
        String browser = config.browser().toString();
        Allure.parameter("Browser", browser);
        if (tags.contains("@mobile")) {
            String device = config.mobileDevice().label();
            Allure.parameter("Device", device);
            Allure.label("parentSuite", browser + " · " + device);
        } else {
            Allure.label("parentSuite", browser);
        }
    }

    /**
     * Called once, after the last scenario, when the browser version is known.
     *
     * @param config         the run's configuration
     * @param browserVersion the version of the browser that ran, or empty when no scenario opened one
     * @throws UncheckedIOException when the results folder cannot be written
     */
    public static void write(TestConfig config, String browserVersion) {
        String environment = String.join("\n",
                "Base.URL=" + config.baseUrl(),
                "Browser." + config.browser() + "=" + browserVersion,
                "Max.pages=" + config.maxPages(),
                "Writes.allowed=" + config.allowWrites(),
                "Java=" + System.getProperty("java.version"),
                "OS=" + System.getProperty("os.name") + " " + System.getProperty("os.arch"));
        Path results = Path.of(System.getProperty("allure.results.directory", "target/allure-results"));
        try {
            Files.createDirectories(results);
            Files.writeString(results.resolve("environment.properties"), environment, StandardCharsets.UTF_8);
            Files.writeString(results.resolve("categories.json"), CATEGORIES, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
