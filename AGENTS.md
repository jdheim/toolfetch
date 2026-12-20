# AGENTS.md

Keep this file up to date with the repository. If you discover outdated information or make changes that affect these instructions, update the relevant sections in the same change. Limit updates to maintaining information already present; do not add new sections unless explicitly requested. Keep it compact: short, concrete instructions only, without explanations that the code or scripts already give. Do not fold long lines: keep each paragraph and list item on one line.

## Project overview

ToolFetch is a CLI for fetching and installing external tools from release URLs (e.g. GitHub releases) using a YAML configuration file.

It is designed for:

- setting up new developer machines quickly and consistently
- reproducible tool installations

## Technology stack

| Area            | Technologies                                                                                                     |
|-----------------|------------------------------------------------------------------------------------------------------------------|
| Build           | Maven (wrapper), Java 25, GraalVM Native Image for the final binary                                              |
| CLI             | PicoCLI                                                                                                          |
| Static analysis | Error Prone with NullAway, JSpecify, Maven Dependency Plugin (`analyze`), OWASP, SonarQube, SpotBugs, ShellCheck |
| Testing         | JUnit Jupiter, Mockito, AssertJ, WireMock, ArchUnit, JaCoCo                                                      |
| Release         | JReleaser, GitHub Actions                                                                                        |

## Commands

| Task                               | Command                                                                                                                                                                  |
|------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Build (`clean install`)            | `scripts/build.sh`; `--native` builds the native binary, `--release` also runs a JReleaser dry-run                                                                       |
| Run one component test class       | `./mvnw -pl test/toolfetch-component-tests -am -Dtest=OsReleaseTest -Dsurefire.failIfNoSpecifiedTests=false test`                                                        |
| Run one E2E test class             | `./mvnw -pl test/toolfetch-e2e-tests -am -Dit.test=ToolFetchHappyE2E -Dfailsafe.failIfNoSpecifiedTests=false -Dtest=none -Dsurefire.failIfNoSpecifiedTests=false verify` |
| Run all tests with coverage        | `scripts/verify.sh --jacoco-scan`                                                                                                                                        |
| Static analysis scans              | `scripts/verify.sh --dependency-analyze`, `--spotbugs-scan`, `--owasp-scan`, `--sonarqube-scan`                                                                          |
| Lint Bash scripts                  | `scripts/shellcheck.sh`                                                                                                                                                  |
| Check for Maven dependency updates | `scripts/verify.sh -v`; `-u` then applies the updates and **commits** each one                                                                                           |
| Native image checks                | `scripts/verify.sh --native-agent-scan` (regenerates `reachability-metadata.json`), `scripts/verify.sh --e2e-native` (E2E tests against the native binary)               |
| Full verification pipeline         | `scripts/verifyAll.sh`                                                                                                                                                   |

## Gotchas

- Use `-am` with `-pl` so the test runs against current module sources, not stale artifacts in the local Maven repository.
- E2E test classes end with `E2E` and run with Maven Failsafe, so select them with `-Dit.test`, not `-Dtest`. Surefire excludes them.
- `scripts/verify.sh --jacoco-scan` must run in an unrestricted test environment.
- `scripts/build.sh` also updates `NOTICE` through `scripts/common/updateNotice.sh`.
- Develop and test on the JVM. A native image build takes long, so check the native image only at the end with `scripts/verifyAll.sh`. It regenerates `reachability-metadata.json` before the native build. You are allowed to run it: the script itself uses the `GITHUB_TOKEN` env variable for its JReleaser dry-run. Just never read, print, or set `GITHUB_TOKEN` yourself.
- Native builds and native agent scans download a GraalVM JDK into `target/jdks` (`setup-graalvm` profile).
- Do not edit the project version in `jreleaser.yml` or the `pom.xml` files. The GitHub Actions release workflows set it in both.

## Repository conventions

Read the relevant file before you start the task and follow it:

- `docs/general-conventions.md` before writing or changing any code, including tests, or `README.md`.
- `docs/testing-conventions.md` before writing or changing tests.
