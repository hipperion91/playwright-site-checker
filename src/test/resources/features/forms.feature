@negative @forms
Feature: Forms refuse wrong input
  Forms found on the crawled pages (up to maxForms of each kind) are filled wrongly and submitted. With
  allowWrites=false (the default) nothing they send reaches the server: the safety guard aborts it in the browser.

  Background:
    Given the site has been crawled

  Scenario: A form with its required fields empty is not sent
    Then a form with its required fields empty is not sent

  Scenario: A form with an invalid email address is not sent
    Then a form with an invalid email address is not sent
