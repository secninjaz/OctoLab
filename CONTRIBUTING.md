# Contributing to OctoLab

Thank you for your interest in contributing to OctoLab!

## Reporting Issues

- Use [GitHub Issues](https://github.com/secninjaz/octolab/issues) for bug reports and feature requests
- Search existing issues before opening a new one
- Include: Android version, OctoLab version, GitLab version (CE/EE), steps to reproduce, expected vs actual behaviour
- For self-hosted instances: indicate if the issue also occurs on gitlab.com

## Security Vulnerabilities

Please do **not** open a public issue for security vulnerabilities. See [SECURITY.md](SECURITY.md).

## Development Setup

1. Fork the repository on GitHub
2. Clone your fork:
   ```bash
   git clone https://github.com/YOUR_USERNAME/octolab.git
   ```
3. Follow the build instructions in [README.md](README.md)
4. Create a feature branch:
   ```bash
   git checkout -b fix/issue-description
   ```

## Pull Requests

- One PR per issue/feature
- Reference the issue: `Fixes #N` in the commit or PR description
- Follow [Conventional Commits](https://www.conventionalcommits.org/) format:
  - `fix(scope): description`
  - `feat(scope): description`
  - `chore(scope): description`
- Keep changes minimal and focused — avoid unrelated cleanup in the same PR
- Ensure the app builds: `./gradlew assembleDebug`
- Test on a real device or emulator with a GitLab account

## New and reworked screens

OctoLab's screens follow GitLab web as closely as a phone allows: the same order, the same words, the same colours. Your GitLab knowledge should carry over.

1. **Look at GitLab web first**, on a phone or a narrow browser window. Note:
   - the order of sections and fields
   - GitLab's wording, in sentence case
   - empty states
   - colours, label pills and icons
   - where the actions are
   - when errors show (after you act, not when the screen opens)
   - what each role and each GitLab tier sees
2. **Start from what the app already has**, before proposing anything new. GitLab decides what a screen shows; the app's existing screens decide how it looks and behaves, so the app stays consistent.
   - Take the app's screen of the same kind as the template, and keep its layout and controls:
     - lists: as Work items
     - item pages: as an issue
     - edit screens: as issue edit
   - Use the shared helpers and screen elements already there (see step 4), such as rows, headers, pills, pickers and loading spinners.
   - Propose something new only when nothing fits, and say why in the proposal. Never redesign a screen that is already in a release unless that is what the issue asks for.
3. **Propose the screen as "GitLab web → app"** in the issue before building it. Map every element, and give a reason for every change made for the phone. Examples:
   - one column
   - rows that open a picker
   - view screens hide empty rows; edit screens list every field

   For bigger screens, add a sketch or mock-up.
4. **Build from the shared pieces** rather than a one-off version:
   - label pills (`UiUtils.formatLabelList`)
   - the picker (`GitLabPickerDialogFragment`)
   - the date picker (`DatePickerDialogFragment`)
   - error messages that give GitLab's reason (`RxUtils`)
   - avatars and logos (`AvatarHandler`)
   - usernames (`ApiHelpers.formatUsername`)

   If something is missing, add it as a shared helper.
5. **Compare before submitting**, the app and GitLab web side by side:
   - light and dark theme
   - turning the phone
   - a small screen
   - an empty state and an error state
   - GitLab Free and a paid tier, where they differ

   Note any deliberate differences in the PR.
6. **Keep fixes small.** A fix to an older screen changes only what it fixes. A full rework of that screen is its own issue.
7. **Be role-aware and instance-aware.**
   - **Roles:** show only what the user's role allows, using the shared role helpers. Think about Guests through Owners, instance admins, and access through a shared group.
   - **Instances:** don't assume a feature exists. Check what GitLab reports, and plan for GitLab Free versus paid tiers, Community versus Enterprise Edition, older versions, and gitlab.com's rate limits.
   - **Missing features:** a feature the server lacks is hidden, and never breaks the screen. Optional GraphQL fields go where they can be retried without them.
   - **Refusals:** use the shared error handling, which shows GitLab's reason.

## Releasing (maintainers)

Changes go under `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md) as they're made. To release, from the repository's root:

```bash
scripts/prepare_release.sh X.Y.Z
```

It sets `versionName` and the next `versionCode` in `app/build.gradle`, turns `## [Unreleased]` into `## [X.Y.Z] - <today>` (with a new empty `## [Unreleased]` above), and writes F-Droid's "What's new" (`metadata/en-US/changelogs/<versionCode>.txt`, at most 500 characters). It commits, tags and pushes nothing: review the changes, then make the signed release commit and tag `vX.Y.Z` as usual.

On a `vX.Y.Z` tag, CI's `check:release` job (`scripts/check_release.py`) fails within a minute if the version, the changelog section or the F-Droid text doesn't match, or the `versionCode` isn't above the previous release's; nothing is published then.

A hotfix takes a fourth version part (`scripts/prepare_release.sh 1.6.8.1`, tag `v1.6.8.1`): its tag runs the same jobs as a `vX.Y.Z` one, and its previous release is `v1.6.8`.

## Code Style

- Java, Android conventions
- No hardcoded secrets, tokens, or instance URLs in source
- No `Log.d` / debug logging in production paths

## License

By contributing, you agree that your contributions will be licensed under the [Apache License 2.0](LICENSE).
