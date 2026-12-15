package qa.sitecheck.crawl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests of {@link LinkKind}: what each kind of href is taken for. */
class LinkKindTest {

    /**
     * Classifies an href found on https://example.com/page.
     *
     * @param href     the href as written
     * @param expected its kind
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "/about                         | PAGE",
        "https://www.example.com/x      | PAGE",
        "/files/report.PDF              | FILE",
        "#section                       | SAME_PAGE_ANCHOR",
        "tel:+40 721 000 000            | PHONE",
        "MAILTO:someone@example.com     | EMAIL",
        "https://wa.me/40721000000      | MESSAGING",
        "https://other.org/            | EXTERNAL",
        "javascript:void(0)             | SCRIPT",
        "sms:+40721000000               | OTHER",
    })
    void classifies(String href, LinkKind expected) {
        URI absolute = URI.create("https://example.com/page").resolve(href.replace(" ", "%20"));
        assertThat(LinkKind.of(href, absolute, host -> host.endsWith("example.com"))).isEqualTo(expected);
    }

    /** An empty href is invalid, whatever the browser makes of it. */
    @Test
    void emptyHrefIsInvalid() {
        assertThat(LinkKind.of("  ", URI.create("https://example.com/page"), host -> true))
                .isEqualTo(LinkKind.INVALID);
    }
}
