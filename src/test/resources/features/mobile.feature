@mobile
Feature: Phones
  The site works on the phone set by mobileDevice.

  Background:
    Given the site has been crawled

  Scenario: Every page declares a mobile viewport
    Then every page declares a mobile viewport

  Scenario: Pages fit the phone's screen
    Then a sample of pages fits the phone's screen

  Scenario: The home page loads on a phone without errors
    When I open the home page
    Then the home page shows content
    And the page shows no errors of the site's own code
