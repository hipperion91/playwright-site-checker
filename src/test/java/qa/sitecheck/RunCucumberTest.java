package qa.sitecheck;

import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectPackages;
import org.junit.platform.suite.api.Suite;

/**
 * Entry point for Maven Surefire and for the IDE's JUnit runner: runs every feature under
 * {@code src/test/resources/features}. Cucumber settings (glue, plugins, parallelism, default tag filter) are in
 * {@code src/test/resources/junit-platform.properties}.
 */
@Suite
@IncludeEngines("cucumber")
@SelectPackages("features")
public class RunCucumberTest {
}
