@accessibility
Feature: Accessibility basics
  The most common faults that keep people using screen readers or keyboards out. Passing them does not make a site
  accessible; failing them means it is not.

  Background:
    Given the site has been crawled

  Scenario: Images have a text alternative
    Then every image has a text alternative

  Scenario: Links have a name
    Then every link has a name people can read

  Scenario: Buttons have a name
    Then every button has a name people can read

  Scenario: Form fields have a label
    Then every form field has a label

  Scenario: Element ids are unique
    Then element ids are unique on every page
