@smoke
Feature: Smoke test
  A quick check that the site is up and its home page works, before the full run.

  Scenario: The site answers
    Then the site answers

  Scenario: The home page loads without errors
    When I open the home page
    Then the home page shows content
    And the page shows no errors of the site's own code
