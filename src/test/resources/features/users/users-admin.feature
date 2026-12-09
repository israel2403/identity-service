Feature: JSON:API user administration

  Background:
    Given a synthetic administrator and contributor

  Scenario: Register a specialist as administrator
    When the administrator registers a specialist
    Then the created user resource has the specialist role

  Scenario: Hide accounts from other contributors
    When the contributor requests the administrator's account
    Then the account is hidden behind a JSON API not found error
