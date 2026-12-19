Feature: One phone per account

  Scenario: A second phone waits until the first one signs out
    Given a synthetic user with a known password
    And the user is signed in on a phone named "Moto G (Ana)" holding 3 unsent recordings
    When the user signs in on another phone
    Then the sign-in is refused naming "Moto G (Ana)" with 3 unsent recordings
    When the first phone signs out
    And the user signs in on another phone
    Then the other phone is signed in

  Scenario: A phone without signal frees the account with a release code
    Given a synthetic user with a known password
    And the user is signed in on a phone named "Moto G (Ana)" holding 3 unsent recordings
    When that phone shows a release code saying 5 recordings are still on it
    And the user signs in on another phone with that code
    Then the other phone is signed in
    And the first phone can no longer renew its sign-in
