# MCP Tool Factory Android v1.0.0

## Status

This is an experimental source release candidate. It is not a verified production release: no final build or instrumentation suite has been run as part of this work.

## Included capabilities

- Local Ktor MCP endpoint with bearer-token authentication.
- Built-in restricted command, file, SQL and Python tools.
- SQLite tool registry and audit history.
- User approval gate for dynamic tool activation.
- Compose tool-management UI.
- Python runtime through Chaquopy.
- JavaScript runtime implementation through Rhino and a restricted shell runtime implementation are present, but the dynamic create/list/call language-selection path remains incomplete.
- Termux package metadata retrieval and SHA-256 helper code are present; jq/curl installation is not complete.
- Android platform helper methods have been added but are not registered as MCP tools.

## Not included or not complete

- OS-enforced Python isolation.
- Functional install_binary_tool for jq or curl.
- Full multi-language tool registration and invocation.
- Configurable network bind host and external-access UI.
- MCP platform tools registration and runtime permission flow.
- C runtime.
- Verified emulator and real-device testing.
- Final release APK build and signature verification.

## Requirements

- Android 8.0 (API 26) or later.
- A device architecture supported by the packaged Chaquopy runtime.

## Local build and installation

See [TESTING.md](TESTING.md). A debug build can be created with:

```sh
gradle --no-daemon assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open the app and start the MCP server. Keep the bearer token private.

## Security warning

Dynamic Python runs inside the app process and is not isolated. Do not execute untrusted code. See [SECURITY.md](SECURITY.md).

## v2.0 roadmap

- OS-enforced worker isolation and resource limits.
- Complete language selection and persistence for Python, JavaScript and Shell; evaluate C runtime.
- Verified binary installation, dependency resolution and approval gates.
- Platform-tool MCP registration and permission UX.
- Configurable private remote access.
- Full instrumentation, emulator and real-device validation.
