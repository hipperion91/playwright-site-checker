@negative
Feature: Wrong addresses
  Addresses that do not exist or make no sense get a clear "not found" or a client error, never a server error,
  and never the server's insides.

  Scenario: A page that does not exist answers "not found"
    When I open a page that does not exist
    Then the site answers that the page was not found
    And the error page helps the visitor on

  Scenario Outline: A malformed address does not break the site: <case>
    When I request the address "<path>"
    Then the site does not answer with a server error
    And the answer reveals nothing of the server's insides

    Examples:
      | case                      | path                                          |
      | lone percent sign         | /%                                            |
      | broken percent escape     | /%zz%                                         |
      | markup in the path        | /<script>alert(1)</script>                    |
      | quote in a parameter      | /?id='                                        |
      | SQL in a parameter        | /?id=1'%20OR%20'1'='1                         |
      | template in a parameter   | /?q={{7*7}}${7*7}                             |
      | huge page number          | /?page=99999999999999999999                   |
      | negative page number      | /?page=-1                                     |
      | encoded null byte         | /index%00.html                                |
      | double slashes            | //////                                        |
      | unicode                   | /%F0%9F%A6%84-ünïcödé                         |

  Scenario Outline: Path traversal does not reach the server's files: <case>
    When I request the address "<path>"
    Then the site does not answer with a server error
    And the answer does not contain "root:x:0:0"

    Examples:
      | case                 | path                                      |
      | encoded slashes      | /..%2f..%2f..%2f..%2fetc%2fpasswd          |
      | double encoding      | /%252e%252e%252f%252e%252e%252fetc/passwd |
      | in a parameter       | /?file=../../../../etc/passwd             |

  Scenario: A very long address does not break the site
    When I request an address with a path of 2000 characters
    Then the site does not answer with a server error
