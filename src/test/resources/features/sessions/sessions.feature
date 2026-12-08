Feature: Session token rotation

  Scenario: Replay revokes the entire refresh token family
    Given a synthetic user with a known password
    When the user logs in and rotates the refresh token
    And the original refresh token is reused
    Then both refresh tokens are rejected
