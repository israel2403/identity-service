Feature: One phone per account

  Scenario: A second phone waits until the first one signs out
    Given a synthetic user with a known password
    And the user is signed in on a phone named "Moto G (Ana)" holding 3 unsent recordings
    When the user signs in on another phone
    Then the sign-in is refused naming "Moto G (Ana)" with 3 unsent recordings
    When the first phone signs out
    And the user signs in on another phone
    Then the other phone is signed in
