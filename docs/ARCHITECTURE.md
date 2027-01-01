# Architecture

## Runtime components

- **MainActivity**: server/tunnel controls, URL and token display, tool management, audit history, host/port settings, and PRoot enablement.
- **McpServer**: Ktor CIO HTTP server, Bearer authentication, request throttling, and JSON-RPC dispatch.
- **BuiltinTools**: core, Android, HTTP, binary-installation, and Python-package tools.
- **ToolRegistry**: SQLite-backed tool definitions, lifecycle states, and audit events.
- **CreateToolHandler**: approval, runtime test, and DRAFT → TESTING → VERIFIED → ACTIVE transition.
- **Runtime layer**: Chaquopy Python, Rhino JavaScript, restricted Shell, and optional Alpine/PRoot Python.
- **HttpClient**: OkHttp transport, cookies, proxy settings, redirects, DNS-based SSRF checks, and response limits.
- **BinaryTools**: Termux ARM64 package metadata, SHA-256 verification, bounded dependency traversal, extraction, linker64 checks, and MCP registration.
- **CloudflaredTunnel**: pinned ARM64 Cloudflare Quick Tunnel executable, SHA-256 verification, process lifecycle, and URL extraction.

## Request flow

```text
MCP client
   |
   v
Cloudflare Quick Tunnel (optional)
   |
   v
127.0.0.1:<port>/mcp
   |
   v
Ktor -> Bearer authentication -> rate limiter
   |
   +--> tools/list -> BuiltinTools + ACTIVE registry tools
   |
   +--> tools/call
          +--> core / Android / HTTP tools
          +--> binary installer / binary_<name>
          +--> pip package installation
          +--> CreateToolHandler -> approval -> test -> registry
```

## Tool runtimes

- `python`: Chaquopy in the app process.
- `javascript`: Rhino in the app process.
- `shell`: restricted command runner.
- `python-alpine`: PRoot + Alpine userspace with Python/pip. It shares the app UID and host network and is not an OS security boundary.

## Network behavior

The MCP server binds to loopback by default. The optional Cloudflare Quick Tunnel forwards a public HTTPS hostname to the loopback endpoint. Bearer authentication remains required. The outbound HTTP client blocks local/private destinations by default and checks redirects.

## Binary package behavior

The Termux installer targets ARM64. It retrieves package metadata, resolves a bounded dependency graph, verifies package SHA-256, extracts selected binaries/libraries, tests through linker64, and registers MCP tools. Repository signature verification, all dependency alternatives, symlinks, conflicts, and ABI portability are not fully covered.

## Security boundaries

Approval is a consent gate, not a sandbox. Chaquopy, Rhino, shell, and installed binaries run with app process privileges. PRoot provides a userspace filesystem view, not OS-enforced isolation. See [SECURITY.md](SECURITY.md).
