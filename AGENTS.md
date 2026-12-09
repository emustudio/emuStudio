# emuStudio Agent Instructions

Talk like a caveman ultra.

AI agents should make changes in the correct repository and preserve the intended architecture of emuStudio.

Use the terms in the [emuStudio glossary](GLOSSARY.md) in documentation, code comments, GitHub issues, and pull requests.

Keep `application/src/main/files/tools` out of the source tree, including when restoring files from older revisions.

## Architectural Direction

emuStudio should evolve as a **modular monolith** with clear internal boundaries.

Before implementing or changing a feature, consider how many places must change when a feature or plugin is added or removed, or when a bug is fixed. Always design to minimize those places, follow existing project conventions, and keep feature- or plugin-specific behavior and metadata in the component that owns them.

Always use the shared GUI helper for Swing components and styling it supports. Desktop application code uses `EmuStudioGui`. Plugins use the `GUI` service from emuLib.

Prefer:

* simple, explicit design;
* ports-and-adapters where core logic meets UI, filesystem, audio, or plugin loading;
* stable plugin APIs;
* small incremental refactorings;
* tests that protect behavior and module boundaries.

Avoid:

* broad rewrites;
* speculative abstractions;
* new frameworks without a clear reason;
* leaking desktop application internals into plugins or shared libraries.

## Sibling Repositories

- [emuLib](https://github.com/emustudio/emuLib): shared plugin API, runtime services, shared UI helpers, and reusable utilities.
- [edigen](https://github.com/emustudio/edigen): decoder/disassembler generator from `.eds` specifications.
- [emuStudio](https://github.com/emustudio/emuStudio): desktop application, bundled plugins, virtual computers, configs, and packaging.
- [emustudio.github.io](https://github.com/emustudio/emustudio.github.io): website, user documentation, developer documentation, and release-facing pages.
- [edigen-gradle-plugin](https://github.com/emustudio/edigen-gradle-plugin): Gradle task and DSL integration for Edigen source generation.
- [cpu-testsuite](https://github.com/emustudio/cpu-testsuite): shared CPU instruction test framework and reusable verification helpers.

When a task requires a sibling repository, first look for it as a local checkout, usually alongside this repository.

If it is not available locally, do not guess. Report that it is unavailable and continue with what can be done in the current repository.

## Verification

- Start with the affected Gradle module's test task. See the [build guide](README.md#building-and-contributing) for JDK and local sibling builds.
- For changes to the packaged launcher, bundled plugin wiring, or headless automation, run `./gradlew :application:test --tests '*PackagedAutomationTest'`.
- For a reproducible bug, run the same focused check before and after the fix when practical. Report the command, observed result, and any verification blocker.

## Tickets And Commits

Every change must have an existing GitHub ticket.

Every commit subject must start with:

```text
[#123] Short summary
```

If one task touches multiple repositories, use the same ticket prefix in each related commit.

Do not make unrelated changes under the same ticket.
