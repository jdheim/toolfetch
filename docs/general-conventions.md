# General conventions

- Preserve the copyright and SPDX headers; follow existing headers for new source files.
- Mark temporary workarounds with `@Patch` and a link to, or a short description of, the reason.

## Documentation

- Keep `README.md` in sync with `../jdheim-docs/docs/toolfetch/index.md`, the ToolFetch page of the documentation site: when you change one, make the
  same change in the other. If `../jdheim-docs` is not cloned, do not clone it; tell the user which changes the page still needs. Leave
  changes there uncommitted: the user commits and pushes them when the version is released.
- The site is built with [Zensical](https://zensical.org), so write that page in its Markdown flavor instead of copying GitHub syntax. For example, use
  `!!! note` with content indented by 4 spaces instead of `> [!NOTE]`, indent content nested in lists by at least 4 spaces, and use full GitHub URLs
  instead of links relative to this repository. Follow the existing page and the extensions enabled in `../jdheim-docs/zensical.toml`.
- Badges, Support and License belong only in `README.md`.

## Maven

- Pin every Maven plugin version as a property in the root `pom.xml`, with an entry in `pluginManagement`.

## Java

- Use explicit Java types; do not use `var`. The exception to this rule is `var` followed by unnamed variable: `_`
- Use the existing JSpecify nullability annotations. Return `@Nullable` for expected absence and throw an exception for failures. Use `Optional` only to consume what a JDK or library API returns; never create one to avoid a null check or a ternary.
- Do not annotate local variables with `@Nullable`: write `Path directory = ...`, not `@Nullable Path directory = ...`. NullAway infers their nullability.
- In Javadoc, reference types by their simple name and import them if needed: write `/// Read by [LogDirectoryStrategy]`, not
  `/// Read by [com.jdheim.toolfetch.command.execution.LogDirectoryStrategy]`.
- Do not initialize Logback when ToolFetch only prints help, version or a usage error (exit code 2) found before the command runs, so these stay
  fast and do not overwrite the log of the previous run. `ToolFetchLogger.getLogger` initializes Logback, so in classes loaded on these paths call
  it only where a message is logged, not in a static field. `ToolFetchLogger.message` is safe to use.
