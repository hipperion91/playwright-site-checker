package qa.sitecheck.context;

import org.junit.jupiter.api.Test;
import qa.sitecheck.config.TestConfig;
import qa.sitecheck.config.TestConfigs;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static qa.sitecheck.context.RequestGuard.Verdict.ALLOW;
import static qa.sitecheck.context.RequestGuard.Verdict.BLOCK_MESSAGING;
import static qa.sitecheck.context.RequestGuard.Verdict.BLOCK_TRACKER;
import static qa.sitecheck.context.RequestGuard.Verdict.BLOCK_UNSAFE_GET;
import static qa.sitecheck.context.RequestGuard.Verdict.BLOCK_WRITE;

/** Unit tests of {@link RequestGuard}: the decisions that keep the tests read-only. */
class RequestGuardTest {

    private static final TestConfig CONFIG = TestConfigs.of(Map.of("baseUrl", "https://example.com"));

    /** By default only reading requests leave the browser. */
    @Test
    void blocksWrites() {
        RequestGuard guard = new RequestGuard(CONFIG);
        assertThat(guard.judge("GET", "https://example.com/contact")).isEqualTo(ALLOW);
        assertThat(guard.judge("head", "https://example.com/")).isEqualTo(ALLOW);
        assertThat(guard.judge("POST", "https://example.com/contact")).isEqualTo(BLOCK_WRITE);
        assertThat(guard.judge("DELETE", "https://cdn.other.com/x")).isEqualTo(BLOCK_WRITE);
        assertThat(guard.judge("PUT", "https://example.com/api/item")).isEqualTo(BLOCK_WRITE);
    }

    /** GETs that act on a plain visit are blocked on the site only. */
    @Test
    void blocksUnsafeGetsOnTheSite() {
        RequestGuard guard = new RequestGuard(CONFIG);
        assertThat(guard.judge("GET", "https://example.com/account/logout")).isEqualTo(BLOCK_UNSAFE_GET);
        assertThat(guard.judge("GET", "https://www.example.com/newsletter/unsubscribe?id=1"))
                .isEqualTo(BLOCK_UNSAFE_GET);
        assertThat(guard.judge("GET", "https://example.com/?action=delete")).isEqualTo(BLOCK_UNSAFE_GET);
        assertThat(guard.judge("GET", "https://example.com/deleted-scenes")).isEqualTo(ALLOW);
        assertThat(guard.judge("GET", "https://other.com/logout")).isEqualTo(ALLOW);
    }

    /** Trackers and messaging apps never get a request. */
    @Test
    void blocksTrackersAndMessaging() {
        RequestGuard guard = new RequestGuard(CONFIG);
        assertThat(guard.judge("GET", "https://www.google-analytics.com/g/collect?v=2")).isEqualTo(BLOCK_TRACKER);
        assertThat(guard.judge("GET", "https://www.googletagmanager.com/gtm.js?id=GTM-X")).isEqualTo(BLOCK_TRACKER);
        assertThat(guard.judge("GET", "https://wa.me/40721000000")).isEqualTo(BLOCK_MESSAGING);
    }

    /** allowWrites lets writes through, for a site the tester owns; unsafe paths stay blocked. */
    @Test
    void allowWritesOnRequest() {
        RequestGuard guard = new RequestGuard(CONFIG, true, false, CONFIG.unsafePaths());
        assertThat(guard.judge("POST", "https://example.com/contact")).isEqualTo(ALLOW);
        assertThat(guard.judge("GET", "https://www.google-analytics.com/g/collect")).isEqualTo(ALLOW);
        assertThat(guard.judge("GET", "https://example.com/logout")).isEqualTo(BLOCK_UNSAFE_GET);
    }
}
