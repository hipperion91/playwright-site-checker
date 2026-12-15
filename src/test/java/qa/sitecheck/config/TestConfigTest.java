package qa.sitecheck.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Unit tests of {@link TestConfig}: how the base URL is read, and which hosts belong to the site. */
class TestConfigTest {

    /**
     * A configuration holding only a base URL.
     *
     * @param baseUrl the base URL, as a user would type it
     * @return the configuration
     */
    private static TestConfig withBaseUrl(String baseUrl) {
        return new TestConfig(Map.of("baseUrl", baseUrl)::get);
    }

    /** A bare host becomes https; the query, the fragment and the trailing slash go. */
    @Test
    void baseUrlIsCleanedUp() {
        assertThat(withBaseUrl("example.com").baseUrl()).isEqualTo("https://example.com");
        assertThat(withBaseUrl("https://example.com/").baseUrl()).isEqualTo("https://example.com");
        assertThat(withBaseUrl("http://example.com/blog/?utm=x#top").baseUrl()).isEqualTo("http://example.com/blog");
        assertThat(withBaseUrl("https://Example.com:8443/shop").origin()).isEqualTo("https://Example.com:8443");
        assertThat(withBaseUrl("https://Example.com:8443/shop").host()).isEqualTo("example.com");
    }

    /** Without a base URL the error says how to give one. */
    @Test
    void missingBaseUrlExplainsWhatToDo() {
        TestConfig config = new TestConfig(key -> null);
        assertThatThrownBy(config::baseUrl).isInstanceOf(IllegalStateException.class).hasMessageContaining("-DbaseUrl");
    }

    /** www and the bare host are the same site; subdomains are first party but not crawled. */
    @Test
    void tellsTheSiteFromOtherHosts() {
        TestConfig config = withBaseUrl("https://www.example.com");
        assertThat(config.isSiteHost("example.com")).isTrue();
        assertThat(config.isSiteHost("WWW.EXAMPLE.COM")).isTrue();
        assertThat(config.isSiteHost("cdn.example.com")).isFalse();
        assertThat(config.isSiteHost(null)).isFalse();
        assertThat(config.isFirstParty("cdn.example.com")).isTrue();
        assertThat(config.isFirstParty("notexample.com")).isFalse();
    }

    /** Keys become environment variables in upper snake case. */
    @Test
    void environmentNames() {
        assertThat(TestConfig.toEnvName("baseUrl")).isEqualTo("BASE_URL");
        assertThat(TestConfig.toEnvName("maxExternalLinks")).isEqualTo("MAX_EXTERNAL_LINKS");
    }
}
