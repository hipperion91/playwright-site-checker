@security
Feature: Security basics
  Read-only checks of what any visitor can see: HTTPS, headers, input shown back, files that should not be public.

  Background:
    Given the site has been crawled

  Scenario: Plain http redirects to https
    Then the plain http address redirects to https

  Scenario: The home page's security headers are reported
    Then the home page's security headers are reported

  @negative
  Scenario: Text sent to the site is never shown back as HTML
    Then text sent to the site is never shown back as HTML

  @negative
  Scenario Outline: <file> is not public
    Then the file "<file>" is not exposed, which would show "<signature>"

    Examples:
      | file                 | signature                                    |
      | /.git/HEAD           | ^ref: refs/                                  |
      | /.git/config         | ^\[core\]                                    |
      | /.env                | ^[A-Z][A-Z0-9_]*=                            |
      | /.DS_Store           | Bud1                                         |
      | /server-status       | Apache Server Status                         |
      | /phpinfo.php         | PHP Version                                  |
      | /wp-config.php.bak   | DB_PASSWORD                                  |
      | /.htpasswd           | ^[^:\s<]+:\$(apr1\|2[aby]\|1)\$              |
