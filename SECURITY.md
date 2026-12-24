# Security

Do not describe a vulnerability in a public issue. Open the **Security** tab of the repository on GitHub and choose **Report a vulnerability**. Only the maintainers will see the report.

Say what an attacker can do, how to reproduce it and which version is affected. Use a local setup and your own test data. Do not open other people's attempts, do not load the production server and do not spend the shared AI budget.

The most important areas are access to other people's letters and photos, bypassing sessions, limits or the daily budget, access to the admin panel and analytics, and leaked keys.

Fixes are released for the latest version in `master`.

## Public CI and secrets

GitHub-hosted runners process PRs from forks on the `pull_request` event with `contents: read`. CI uses synthetic credentials, a fake OpenAI and a test database. Actions and the scanner image are pinned to verified identifiers. Checkout does not leave a token in the Git configuration. Only the image publishing job gets `packages: write`: it runs on pushes to the main branch after the server checks and never in a PR. The history scan publishes only masked results.

Local checks run outside GitHub Actions. The workstation is not connected as a runner of the public repository. New contributions are checked locally in a clean environment without production secrets. When you publish the repository, restrict its access to organisation secrets, keep production secrets with the hosting platform and make `Quality gate` a required check. Turn on GitHub secret scanning and push protection where they are available. [GitHub Actions security](https://docs.github.com/en/actions/reference/security/secure-use), [settings for PRs from forks](https://docs.github.com/en/repositories/managing-your-repositorys-settings-and-features/enabling-features-for-your-repository/managing-github-actions-settings-for-a-repository)
