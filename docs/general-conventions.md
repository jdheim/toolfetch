# General conventions

- Preserve the copyright and SPDX headers; follow existing headers for new source files.

## Java

- Use explicit Java types; do not use `var`. The exception to this rule is `var` followed by unnamed variable: `_`
- Use the existing JSpecify nullability annotations. Return `@Nullable` for expected absence, or `Optional` when it adds value, such as for chained calls; throw an exception for failures.
- Do not initialize Logback when ToolFetch only prints help, version or a usage error (exit code 2) found before the command runs, so these stay
  fast and do not overwrite the log of the previous run. `ToolFetchLogger.getLogger` initializes Logback, so in classes loaded on these paths call
  it only where a message is logged, not in a static field. `ToolFetchLogger.message` is safe to use.
