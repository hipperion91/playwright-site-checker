# playwright-site-checker

Give it a URL and it checks the whole site, with both positive and negative tests. It is built with Java 21,
Playwright, Cucumber and Maven.

```bash
./mvnw test -DbaseUrl=https://example.com
```

The crawler opens the site's pages in a real browser, so pages built by JavaScript are covered too. It follows
the site's links and its sitemap, up to `maxPages`. Every check below then runs on each page it found. Problems are
collected, so one failing scenario lists every page that has the problem, not only the first.

## Requirements

- JDK 21 or newer. The Maven wrapper downloads Maven itself.
- Install the Playwright browsers once:

  ```bash
  ./mvnw test-compile exec:java -Dexec.args="install chromium"
  ```

## What it checks

| Feature | Tag | Checks |
|---|---|---|
| `smoke.feature` | `@smoke` | The site answers (valid certificate). The home page has a title and content, with no errors in the console. |
| `pages.feature` | `@pages` | Every page answers 2xx, has a `<title>` and `lang`, and loads all its images. No errors from the site's own scripts or files. No mixed content. Slow pages and duplicate titles are warnings. |
| `links.feature` | `@links` | Internal links and files work. `#anchors` find their target. hrefs are valid, `mailto:` and `tel:` are well-formed. Links to other websites are not broken (`@external`). `target=_blank` without noopener is a warning. |
| `seo.feature` | `@seo` | robots.txt does not shut the site out. Sitemap URLs are on the site and answer 200. The home page is not `noindex`. Description, canonical, H1 and title length are warnings. |
| `accessibility.feature` | `@accessibility` | Images have `alt`, links and buttons have names, and form fields have labels. Ids that labels or ARIA attributes point to are not duplicated. |
| `mobile.feature` | `@mobile` | Every page has a viewport meta tag. Sample pages do not scroll sideways on the phone. The home page works on the phone. |
| `errors.feature` | `@negative` | An unknown page answers 404, not a "soft 404", and its error page links back. Malformed addresses never cause a 5xx or show stack traces or SQL errors. Path traversal does not reach `/etc/passwd`. |
| `forms.feature` | `@negative @forms` | Forms with empty required fields, or with an invalid email address, are not sent. |
| `security.feature` | `@security` | http redirects to https. Input is not reflected as HTML (XSS). `.git`, `.env`, `server-status` and similar files are not public. Security headers, cookie flags and server versions are warnings. |

Warnings are attached to the report and never fail a scenario.

Run a subset with a tag expression:

```bash
./mvnw test -DbaseUrl=https://example.com -Dcucumber.filter.tags=@smoke
./mvnw test -DbaseUrl=https://example.com "-Dcucumber.filter.tags=not @external and not @mobile"
```

## Safe by default

These tests can be pointed at a production site:

- **Nothing is written.** Every request other than GET, HEAD and OPTIONS is aborted inside the browser. Forms are
  submitted, but their POST never reaches the server. `allowWrites=true` turns this off; use it only on a site you
  own.
- **No dangerous GETs.** Addresses that match `unsafePaths` (logout, unsubscribe, delete...) are never requested.
- **No tracking.** Analytics and ad trackers are blocked, so test runs do not count as visits. Messaging apps
  (WhatsApp, Messenger, Telegram) are never contacted.
- **Polite.** robots.txt is respected. At most 3 parallel workers run. An HTTP 429 counts as "not verified", not as
  a failure.

## Settings

Each setting can come from a system property (`-DmaxPages=20`), an environment variable (`MAX_PAGES=20`), or
[`config.properties`](src/test/resources/config.properties), checked in that order.

| Key | Default | Meaning |
|---|---|---|
| `baseUrl` | (required) | The site. A path limits the crawl to that section: `https://example.com/blog` |
| `browser` | `chromium` | `chromium`, `firefox` or `webkit` |
| `mobileDevice` | `iphone13` | `iphone13` or `pixel7`, for `@mobile` scenarios |
| `headless` | `true` | `false` to watch the browser |
| `maxPages` | `50` | The most pages the crawler opens |
| `crawlQueries` | `false` | Whether to follow links with a `?query` |
| `respectRobotsTxt` | `true` | Whether to skip paths that robots.txt disallows |
| `extraPaths` | | Pages no link leads to, comma separated: `/landing,/promo` |
| `allowWrites` | `false` | Let POST and other writes through (only for your own test environment) |
| `unsafePaths` | logout, delete... | A regex of GETs that are never requested |
| `blockTrackers` | `true` | Whether to block analytics and ads |
| `maxExternalLinks` | `100` | The most links to other websites checked |
| `mobilePages` | `10` | Pages opened again on the phone |
| `maxForms` | `10` | Forms tried per form check |
| `slowPageMs` | `5000` | Pages slower than this are reported as warnings |

## Reports

- Cucumber HTML: `target/cucumber/report.html`
- Allure: `./mvnw allure:serve`. It includes the crawl summary, every problem and warning, and for each failure a
  screenshot, the Playwright trace and the console log.
- Open a trace: `./mvnw exec:java -Dexec.args="show-trace target/traces/<file>.zip"`

## Project layout

```
src/test/java/qa/sitecheck/
  config/   TestConfig (settings), BrowserName, MobileDevice
  context/  TestContext (one per scenario), BrowserSessions (one Playwright per thread),
            RequestGuard (the read-only guard), GuardedContexts, ConsoleErrorCollector, Problems, HttpCheck
  crawl/    SiteCrawler (one crawl per run), CrawlScope, RobotsTxt, Sitemap, CrawledPage, PageLink, LinkKind, SiteForm
  steps/    step definitions, one class per feature
src/test/resources/features/   the .feature files
```

To add a check:

1. Write a scenario in a feature file.
2. Implement its step with `SiteCrawler.shared()`, which returns every crawled page with its rendered DOM (jsoup),
   links, headers and errors.
3. Report each page's problems through `Problems`.

Most checks never need to open the page again.

## Development

```bash
./mvnw test "-Dtest=*Test,!RunCucumberTest"   # Checkstyle, compile and unit tests: no browser, no site
```

Checkstyle runs in the `validate` phase. It requires Javadoc on every type and method, and lines of at most 120
characters. CI (`.github/workflows/ci.yml`) runs this verify step on every push, then the features against the
`BASE_URL` repository variable, or a site you name under Actions → CI → Run workflow.
