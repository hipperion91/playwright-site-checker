@seo
Feature: Search engines
  Search engines can find and read the site.

  Background:
    Given the site has been crawled

  Scenario: robots.txt lets search engines in
    Then robots.txt lets search engines in

  Scenario: The sitemap lists only working pages
    Then the sitemap lists only working pages of the site

  Scenario: The home page can be indexed
    Then the home page can be indexed by search engines

  Scenario: Pages missing the usual search tags are reported
    Then pages missing the usual search tags are reported
