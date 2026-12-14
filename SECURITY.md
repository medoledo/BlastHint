# Security Policy

## Supported versions

Security fixes are provided for the latest 1.x release.

## Reporting a vulnerability

Please do **not** open a public issue for a security problem.

Use GitHub's private vulnerability reporting:

1. Open the repository's **Security** tab.
2. Choose **Advisories → Report a vulnerability**.

Include the affected version, a description, reproduction steps, and any
relevant logs. Remove personal information first.

## Scope

BlastHint has no network permission and no remote code loading. The most
relevant areas are:

- accessibility-service behavior and overlay handling
- screenshot lifecycle and memory handling
- local file writes (debug view diagnostics)
- release signing and CI secrets

Reports about the game itself, or about using third-party assistants in
violation of a game's terms of service, are out of scope.
