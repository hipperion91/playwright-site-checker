package qa.sitecheck.crawl;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Unit tests of the {@link Sitemap} parser. */
class SitemapTest {

    /** Page addresses are read, unescaped, with or without CDATA, and child sitemaps are told apart. */
    @Test
    void readsPagesAndChildSitemaps() {
        String pages = """
                <?xml version="1.0" encoding="UTF-8"?>
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <url><loc>https://example.com/</loc></url>
                  <url>
                    <loc> https://example.com/search?a=1&amp;b=2 </loc>
                    <lastmod>2026-01-01</lastmod>
                  </url>
                  <url><loc><![CDATA[https://example.com/cdata]]></loc></url>
                </urlset>""";
        assertThat(Sitemap.pageUrls(pages)).containsExactly("https://example.com/",
                "https://example.com/search?a=1&b=2", "https://example.com/cdata");
        assertThat(Sitemap.childSitemaps(pages)).isEmpty();

        String index = """
                <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <sitemap><loc>https://example.com/sitemap-pages.xml</loc></sitemap>
                </sitemapindex>""";
        assertThat(Sitemap.childSitemaps(index)).containsExactly("https://example.com/sitemap-pages.xml");
        assertThat(Sitemap.pageUrls(index)).isEmpty();
    }
}
