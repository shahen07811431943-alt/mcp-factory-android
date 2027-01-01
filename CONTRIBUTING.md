# Contributing

## Before changing code

- Read README.md and the documents in docs/.
- Keep workflow triggers manual-only: `on: workflow_dispatch`.
- Do not add `push` or `pull_request` triggers without explicit maintainer approval.
- Do not run GitHub Actions unless the maintainer explicitly requests it.
- Do not claim a feature or test works unless the source and test evidence support that claim.

## Development

- Use JDK 17 and the repository's Android/Gradle toolchain.
- Keep Android code Kotlin type-safe and document permission requirements.
- Add instrumentation coverage for runtime and MCP behavior.
- Treat dynamic code as untrusted input. Do not describe in-process runtimes as sandboxes.
- Verify downloaded artifacts against authenticated, authoritative metadata before extraction or execution.
- Keep secrets, tokens and signing keystores out of Git.

## Pull requests

- Describe the behavior change, security implications and manual validation performed.
- List tests added and tests actually run.
- Call out incomplete functionality explicitly.
- Do not merge a release candidate before build, instrumentation and device checks are complete.


## Workflow policy

Both Android workflows must remain configured for manual `workflow_dispatch` only. Do not add automatic push, pull-request, or scheduled triggers without explicit project-owner approval.
