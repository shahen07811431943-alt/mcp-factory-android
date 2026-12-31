# Changelog

All notable changes to this project are documented here.

## [1.0.0] - 2026-12-31

- Added Android MCP server foundation with bearer authentication.
- Added built-in command, file, SQL and Python tool surfaces.
- Added tool registry, audit log and management UI.
- Added Python runner abstraction and incomplete sandbox skeleton.
- Added Rhino JavaScript and restricted shell runtime implementations.
- Added Termux metadata retrieval and SHA-256 verification helper.
- Added Android platform helper implementation.
- Added local MCP end-to-end script and developer/security documentation.
- Release remains experimental; see RELEASE_NOTES_v1.0.0.md.

## M24–M28 source updates

- Added optional Cloudflare Quick Tunnel startup with pinned ARM64 binary and SHA-256 verification.
- Added HTTP client tools, cookies, proxy configuration, User-Agent settings, redirect handling and default SSRF checks.
- Added approval-gated Termux ARM64 binary installation and binary tool registration.
- Added optional Alpine/PRoot Python userspace runtime and pip package installation.
- Expanded the management UI with tunnel status, active tool count, recent audit events, last-used display and PRoot settings.
- Updated architecture, security, testing, external access and release documentation.
- Build and runtime validation remain pending; these source updates do not establish release readiness.
