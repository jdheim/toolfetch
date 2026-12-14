# Testing conventions

## Java

- Put component tests in `test/toolfetch-component-tests`, in the same package as the production class. Put E2E tests in
  `test/toolfetch-e2e-tests`, named `*E2E`. Put shared test helpers in `test/toolfetch-test-steps`.
- When the class under test is instantiated, create it in `@BeforeEach`.
- Do not use `@MethodSource` in parameterized tests. Instead, use a common private method called by other `@Test` methods.
- Use static imports for Mockito and AssertJ.
- If possible, prefer `Path tempDir` preparation over mocking.
- Use statically imported Mockito factories such as `mock()` and `mockStatic()`. Let their generic type be inferred from the assignment; do not pass a
  `.class` literal.
- Do not use reflection to achieve a testing goal. The only exception is `AssertionSteps.assertNotInstantiable`, because a private
  constructor cannot be tested any other way.

## Coverage

- Maintain 100% JaCoCo **instruction** and **branch coverage** for the code you add or change.
- The scan does not fail on lower coverage, so check the report. Verify coverage **only** from
  `test/toolfetch-test-coverage/target/site/jacoco-aggregate-all/`: `index.html` or a class-specific report, for example
  `test/toolfetch-test-coverage/target/site/jacoco-aggregate-all/toolfetch-services/com.jdheim.toolfetch.service.info/JavaHome.java.html` for
  `com.jdheim.toolfetch.service.info.JavaHome` coverage.
