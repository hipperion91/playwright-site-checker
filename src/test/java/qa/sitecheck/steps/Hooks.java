package qa.sitecheck.steps;

import com.microsoft.playwright.assertions.PlaywrightAssertions;
import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.Before;
import io.cucumber.java.BeforeAll;
import io.cucumber.java.Scenario;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qa.sitecheck.config.TestConfig;
import qa.sitecheck.context.AllureEnvironment;
import qa.sitecheck.context.BrowserSessions;
import qa.sitecheck.context.TestContext;
import qa.sitecheck.context.WorkerLimit;

/** Run and scenario lifecycle: see {@link TestContext} for how the browser page is set up and torn down. */
public class Hooks {

    private static final Logger LOG = LoggerFactory.getLogger(Hooks.class);

    private final TestContext context;

    /**
     * Receives the scenario's context from PicoContainer.
     *
     * @param context the scenario's browser page and settings
     */
    public Hooks(TestContext context) {
        this.context = context;
    }

    /** Before any scenario: checks the settings, refuses too many workers, sets the assertions' default wait. */
    @BeforeAll
    public static void beforeRun() {
        TestConfig config = TestConfig.get();
        LOG.info("Checking {}", config);
        WorkerLimit.check();
        PlaywrightAssertions.setDefaultAssertionTimeout(config.timeoutMs());
    }

    /** After the last scenario: writes the run's settings and browser version into the Allure report. */
    @AfterAll
    public static void afterRun() {
        AllureEnvironment.write(TestConfig.get(), BrowserSessions.browserVersion());
    }

    /**
     * Labels the scenario in Allure and prepares its context.
     *
     * @param scenario the scenario that starts
     */
    @Before
    public void startScenario(Scenario scenario) {
        AllureEnvironment.labelScenario(TestConfig.get(), scenario.getSourceTagNames());
        context.start(scenario);
    }

    /** Attaches the evidence of a failure and closes the scenario's browser. */
    @After
    public void finishScenario() {
        context.finish();
    }
}
