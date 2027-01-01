# MCP Tool Factory Android v1.0.0

## Release status

Experimental source candidate. M24–M28 source changes are present, but no APK build, instrumentation run, emulator run, or real-device validation has been performed. This is not a verified production release.

## Source capabilities

- Authenticated local MCP HTTP endpoint and SQLite tool registry.
- Six core built-in tools and seven Android platform tools.
- Dynamic Python, JavaScript, and restricted Shell runtimes.
- Optional Alpine/PRoot Python userspace runtime.
- HTTP client and settings tools with default SSRF protections and size limits.
- Approval-gated Termux ARM64 binary installation and external HTTPS binary installation with SHA-256 checks.
- Optional Cloudflare Quick Tunnel with a pinned ARM64 executable.
- Compose UI for server/tunnel, tools, audit, host/port/token, and PRoot settings.

## Important limitations

- The MCP endpoint implements authenticated JSON-RPC POST and GET /health; full Streamable HTTP GET/SSE/session behavior is not claimed.
- Claude Desktop compatibility has not been tested; remote MCP support depends on client version and configuration.
- Quick Tunnel is public internet exposure. The bearer token grants tool-call access.
- PRoot is not OS-enforced isolation. It shares the app UID and host network.
- Binary installation is ARM64/Termux-oriented, not universal; repository signature verification and complete dependency/symlink handling remain incomplete.
- HTTP large-file paths buffer data in memory; the configured 500 MB limit is not a guarantee of safe memory use.
- Android permission UX and complete coverage for all platform tools remain incomplete.
- Instrumentation sources exist but have not been executed; some older tests may need constructor updates.

## Build

```sh
gradle --no-daemon assembleDebug
```

Release signing requires an owner-provided keystore and the environment variables documented in README.md.

## Release gate

A successful build must be followed by instrumentation and device validation before the project can be called release-ready. M1 and M7 remain deferred. Both workflows are configured for manual dispatch only.
