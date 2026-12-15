package qa.sitecheck.context;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;
import java.util.function.UnaryOperator;

/** Be gentle with a live site: a run that would use more than {@link #MAX_WORKERS} parallel workers is refused. */
public final class WorkerLimit {

    static final int MAX_WORKERS = 3;
    static final String PARALLEL = "cucumber.execution.parallel.enabled";
    static final String STRATEGY = "cucumber.execution.parallel.config.strategy";
    static final String PARALLELISM = "cucumber.execution.parallel.config.fixed.parallelism";

    /** Only static methods: never instantiated. */
    private WorkerLimit() {
    }

    /**
     * Checks the settings of this run: {@code -D} wins over {@code junit-platform.properties}.
     *
     * @throws IllegalStateException when the run would use more workers than allowed
     */
    public static void check() {
        Properties file = junitPlatformProperties();
        check(key -> System.getProperty(key, file.getProperty(key)));
    }

    /**
     * Only the fixed strategy is allowed: the dynamic one, the default, sizes the pool by the number of CPU cores.
     *
     * @param settings looks up a Cucumber setting by key; null when it is not set
     * @throws IllegalStateException when parallel runs use another strategy or more than {@link #MAX_WORKERS} workers
     */
    static void check(UnaryOperator<String> settings) {
        if (!Boolean.parseBoolean(settings.apply(PARALLEL))) {
            return;
        }
        if (!"fixed".equals(settings.apply(STRATEGY))) {
            throw new IllegalStateException(STRATEGY + "=" + settings.apply(STRATEGY)
                    + ": use the fixed strategy, with at most " + MAX_WORKERS
                    + " workers, against a live site");
        }
        String workers = settings.apply(PARALLELISM);
        if (workers != null && Integer.parseInt(workers.trim()) > MAX_WORKERS) {
            throw new IllegalStateException(PARALLELISM + "=" + workers + ": at most " + MAX_WORKERS
                    + " workers are allowed against a live site");
        }
    }

    /**
     * Reads the Cucumber settings that apply when no {@code -D} overrides them.
     *
     * @return the keys of {@code junit-platform.properties}, or none when it is missing
     * @throws UncheckedIOException when the file exists but cannot be read
     */
    private static Properties junitPlatformProperties() {
        Properties properties = new Properties();
        try (InputStream in = WorkerLimit.class.getClassLoader().getResourceAsStream("junit-platform.properties")) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }
}
