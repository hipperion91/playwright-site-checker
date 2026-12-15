@pages
Feature: Every page works
  The crawler opens the site's pages in a real browser, following its links and its sitemap up to maxPages,
  and every check below covers each of those pages.

  Background:
    Given the site has been crawled

  Scenario: Every page answers without an error
    Then every page answers without an error

  Scenario: Every page has a title and a language
    Then every page has a title and declares its language

  Scenario: Every image loads
    Then every image on every page loads

  Scenario: No page shows errors in the browser console
    Then no page shows errors of the site's own code

  Scenario: No secure page loads insecure content
    Then no secure page loads insecure content

  Scenario: Slow pages and duplicate titles are reported
    Then slow pages and duplicate titles are reported
