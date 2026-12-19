# SchemaGuard

**Catch breaking API changes before they reach production.** SchemaGuard compares two OpenAPI 3 specifications and produces a CI-friendly compatibility report.

## Quick start

Requires Java 21. Build the self-contained CLI with `gradle jar`, then run:

```sh
java -jar build/libs/schemaguard-0.1.0.jar openapi-old.yaml openapi-new.yaml
```

JSON output is available with `--format json`. Exit codes: `0` compatible, `1` breaking changes found, `2` invalid input or specification.

## Checks in the first release

- Removed paths and HTTP operations.
- Removed parameters, new required parameters, and changed parameter types.
- Removed responses or response content types.
- Removed request body/content types and changed body/response schema types or fields.
- Newly required response or request properties.

## Design

```mermaid
flowchart LR
  Old[Baseline OpenAPI] --> Parse[Swagger Parser]
  New[Candidate OpenAPI] --> Parse
  Parse --> Compare[Compatibility rules]
  Compare --> Text[Text report]
  Compare --> Json[JSON report]
  Compare --> Exit[CI exit code]
```

The initial release focuses on deterministic local diffing. Advanced composition (`allOf`/`oneOf`), full semantic format/range analysis, baseline selection in the GitHub Action, and richer SARIF annotations are follow-up work.

## Stack

Java 21 · Gradle · Picocli · Swagger Parser · Jackson · JUnit 5
