# Releasing

A release is a `vX.Y.Z` tag on `main`. Pushing the tag starts [release.yml](../.github/workflows/release.yml), which publishes the [GitHub release](https://github.com/maikotrindade/mobile-tester-agent/releases).

## What a release contains

| Asset | What it is |
|---|---|
| `mobile-tester-agent-X.Y.Z.jar` | The backend with all its dependencies. Needs Java 21 and `adb` |
| `SHA256SUMS` | Checksum of the jar |
| Source code | Added by GitHub. Has the dashboard, the skills and the MCP server |

The dashboard is not in the jar. It needs your own Firebase keys at build time, so run it from the source code.

## Choose the version

The version in [build.gradle.kts](../build.gradle.kts) is the only one to change. The API, the scenario format and the environment variables are what users depend on.

| Change | From 1.0.0 | Before 1.0.0 |
|---|---|---|
| Breaks something users depend on | major | minor |
| Adds a capability | minor | minor |
| Only fixes | patch | patch |

A version with a suffix, such as `0.2.0-rc.1`, is published as a pre-release.

## Make a release

1. On a branch such as `chore/release-0.2.0`, set `version` in `build.gradle.kts`.
2. In [CHANGELOG.md](../CHANGELOG.md), move the notes from `Unreleased` to a `## [0.2.0] - YYYY-MM-DD` section, and update the links at the end of the file.
3. Preview the notes. This fails if the version has none:

   ```bash
   scripts/release-notes.sh
   ```

4. Merge the pull request as `chore: release 0.2.0`.
5. Optional: rehearse on `main`. This runs every check and keeps the jar as a workflow artifact, but publishes nothing:

   ```bash
   gh workflow run release.yml
   ```

6. Tag `main` and push the tag:

   ```bash
   git switch main && git pull
   git tag -a v0.2.0 -m "v0.2.0"
   git push origin v0.2.0
   ```

The workflow then:

1. Runs the backend, skill, MCP and dashboard checks, the same ones as on a pull request.
2. Checks that the tag is on `main` and matches the version, and that the changelog has notes for it.
3. Builds the jar and starts it once.
4. Signs the provenance of the jar.
5. Publishes the release, with the changelog notes followed by the list of merged pull requests.

## When something goes wrong

- **The workflow failed before publishing.** For a passing problem, re-run the failed jobs. If the code needs a fix, delete the tag with `git push --delete origin v0.2.0` and `git tag -d v0.2.0`, merge the fix, and tag again.
- **A published release is broken.** Don't move its tag or replace its files, since people may already use them. Release a new patch version, and say in the notes of the broken one which version to use.

## Verify a download

```bash
sha256sum -c SHA256SUMS
```

```bash
gh attestation verify mobile-tester-agent-0.1.0.jar --repo maikotrindade/mobile-tester-agent
```
