package qa.sitecheck.context;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/** The cap on parallel workers that keeps a run from overloading a live site. */
class WorkerLimitTest {

    /**
     * Checks a parallel run with the given settings.
     *
     * @param strategy the Cucumber parallel strategy
     * @param workers  the number of workers
     */
    private static void check(String strategy, String workers) {
        WorkerLimit.check(Map.of(WorkerLimit.PARALLEL, "true", WorkerLimit.STRATEGY, strategy,
                WorkerLimit.PARALLELISM, workers)::get);
    }

    /** Three workers, or a run that is not parallel, pass. */
    @Test
    void acceptsUpToThreeWorkers() {
        assertThatCode(() -> check("fixed", "3")).doesNotThrowAnyException();
        assertThatCode(() -> WorkerLimit.check(key -> null)).doesNotThrowAnyException();
    }

    /** A fourth worker is refused. */
    @Test
    void refusesMore() {
        assertThatIllegalStateException().isThrownBy(() -> check("fixed", "4")).withMessageContaining("at most 3");
    }

    /** The dynamic strategy, also the default when none is set, is refused. */
    @Test
    void refusesAPoolSizedByTheCpu() {
        assertThatIllegalStateException().isThrownBy(() -> check("dynamic", "1"));
        assertThatIllegalStateException()
                .isThrownBy(() -> WorkerLimit.check(Map.of(WorkerLimit.PARALLEL, "true")::get));
    }
}
