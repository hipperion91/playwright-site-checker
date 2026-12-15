@links
Feature: Links
  Every link of every crawled page leads somewhere, is well written, and tells people where it goes.

  Background:
    Given the site has been crawled

  Scenario: Links to the site's own pages and files work
    Then every link to the site leads to a working page

  Scenario: Links to a part of a page find it
    Then every link to a part of a page finds it

  Scenario: Links have valid addresses
    Then every link has a valid address

  Scenario: Email and phone links are well-formed
    Then every email and phone link is well-formed

  Scenario: Links opening a new tab are reported
    Then links opening a new tab are reported when they lack noopener

  @external
  Scenario: Links to other websites are not broken
    Then links to other websites are not broken
