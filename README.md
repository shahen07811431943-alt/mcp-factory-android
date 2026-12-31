# MCP Tool Factory Android v1.0.0

<sub>Experimental release candidate — build and device validation pending.</sub>

An Android application that exposes a local MCP server over loopback. The Android app is the tool host; an external AI client connects to it as an MCP client. The cloud model is not embedded in the APK.

## Technology

- Kotlin, Android SDK 35, minimum Android 8.0 (API 26)
- Jetpack Compose / Material 3
- Ktor CIO HTTP server
- Chaquopy with Python 3.12
- SQLite tool registry and audit log
- JDK 17, Gradle 8.9

## Current implementation

### MCP server

- GET /health returns "ok".
- Authenticated POST /mcp supports initialize, ping, tools/list, and tools/call.
- The server binds to 127.0.0.1 only. The default port is 8765; the port can be changed in Settings.
- A random 256-bit bearer token is shown in the app. Settings can regenerate it; clients must then use the new token.
- The built-in tools are exec_command, run_python, read_file, write_file, sql_query, and create_tool.
- exec_command is a fixed allowlist (pwd, ls, cat, echo, uname), not a general shell.
- File operations are restricted to the app-private filesDir/sandbox directory. Absolute paths and canonicalized path escapes are rejected.
- sql_query accepts a single read-only SELECT, opens the database read-only, rejects comments and statement separators, and limits results to 500 rows.
- Dynamic tools define run(args); JSON arguments are decoded to a Python dictionary. The factory executes the submitted test code with the tool code before activation. Only ACTIVE tools are callable/listed.
- The management UI provides ALL / ACTIVE / REJECTED filters, tool details, disable/delete actions, the latest 100 audit events, port configuration, and token regeneration.

### Test source

- BuiltinToolsTest.kt contains instrumentation tests for the six built-in tools.
- CreateToolFlowTest.kt covers dictionary bracket access, args.get(), successful invocation, and rejection of a failing test.
- These tests have been authored but have not been executed. No emulator or CI validation is claimed.
- tests/mcp-e2e.sh is a local HTTP-level test script.

## Supported tool languages

- **Python:** Chaquopy, in-process. Trusted code only; not OS-isolated.
- **JavaScript:** Rhino embedded JavaScript engine. Tools expose `function run(args) { ... }`.
- **Shell:** restricted `/system/bin/sh` runner. Only `pwd`, `ls`, `cat`, `echo`, and `uname` are accepted; shell operators, substitutions, multiline commands, absolute paths and parent traversal are rejected.
- **C:** deferred to v2.0. No C compiler or interpreter is shipped.

The language runtime implementations are present, but the end-to-end `create_tool` language-selection and persistence path is not yet complete. Do not assume JavaScript or Shell tools can be registered and called through MCP until that integration is finished and tested.

## Local build and test

Requirements: JDK 17, Android SDK 35, Android platform/build tools 35.0.0, Python 3.12, Gradle 8.9, adb, curl, and python3.

Build the debug APK:

    gradle --no-daemon assembleDebug

APK output:

    app/build/outputs/apk/debug/app-debug.apk

Install on a connected Android device:

    adb install -r app/build/outputs/apk/debug/app-debug.apk

Open the app, press Start MCP Server, and copy the displayed bearer token. To run the end-to-end script from the connected computer, forward the phone's loopback port:

    adb reverse tcp:8765 tcp:8765
    MCP_BASE_URL=http://127.0.0.1:8765 MCP_TOKEN='PASTE_TOKEN_HERE' bash tests/mcp-e2e.sh

The script initializes the protocol, verifies all six built-ins, requests creation of add_numbers, calls it with (2, 3) and (5, 7), then checks /health. Approve the tool-creation dialog on the phone when it appears. If you configured a different server port, use that port in both the adb reverse command and MCP_BASE_URL.

## Developer documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Testing](docs/TESTING.md)
- [Security](docs/SECURITY.md)
- [External access](docs/EXTERNAL_ACCESS.md)
- [Release notes v1.0.0](docs/RELEASE_NOTES_v1.0.0.md)
- [Changelog](CHANGELOG.md)
- [Contributing](CONTRIBUTING.md)

## External access

See [docs/EXTERNAL_ACCESS.md](docs/EXTERNAL_ACCESS.md) for temporary Cloudflare Quick Tunnel testing and private Tailscale access. The server remains bound to loopback; a configurable network bind address has not been implemented.

## Release signing

No signing keystore or private key is committed to this repository. Create and protect your own keystore:

    keytool -genkeypair -v -keystore mcp-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias mcpfactory

Set these environment variables before building locally:

- ANDROID_KEYSTORE_PATH
- ANDROID_KEYSTORE_PASSWORD
- ANDROID_KEY_ALIAS
- ANDROID_KEY_PASSWORD

Then run:

    gradle --no-daemon assembleRelease

The signed APK is written to app/build/outputs/apk/release/app-release.apk. Keep the keystore and passwords outside Git. The manually dispatched GitHub build workflow produces a release APK only when the repository secrets ANDROID_KEYSTORE_BASE64, ANDROID_KEYSTORE_PASSWORD, ANDROID_KEY_ALIAS, and ANDROID_KEY_PASSWORD are configured. The workflows are currently configured for manual dispatch only; automatic push and pull-request triggers are disabled.

## Python isolation (M4)

**Current state: not isolated.** The production runtime remains Chaquopy inside the Android application process. The app-private file boundary used by file tools does not restrict Python, and no network or OS resource isolation is enforced.

A common `PythonRunner` interface now exists. `PythonRuntime` implements it using Chaquopy, while `SandboxedPythonRuntime` is only a `ProcessBuilder` skeleton that prepares a command using `/system/bin/linker64` and then explicitly throws `NotImplementedError`. It is not wired as the active runtime and must not be described as a working sandbox.

Completing this design requires:
- A compatible Android `libpython3.12.so`, Python standard library and native dependencies for each supported ABI.
- A verified linker64 invocation and controlled runtime/library search paths.
- A bounded IPC protocol between the app and worker process.
- OS-enforced file and network restrictions plus CPU, memory, execution-time and output limits.
- Lifecycle management and termination of the worker process.

## install_binary_tool (M5)

**Current state: installer skeleton only.** `BinaryInstaller` and `TermuxBinaryInstaller` define metadata retrieval, SHA-256 verification, .deb extraction and linker64 execution. SHA-256 verification is implemented and rejects invalid hash strings, missing files and mismatches.

The official Termux aarch64 package index configured in the skeleton is:

`https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages`

Metadata retrieval, safe .deb extraction, dependency resolution, linker64 execution and MCP tool registration are TODOs. A package SHA-256 must be obtained from the official metadata and verified against the downloaded artifact before extraction; no fixed hash is invented or trusted in this skeleton. The installer does not currently install jq or expose a functioning `install_binary_tool` MCP tool.

## Security status and limitations

See [docs/SECURITY.md](docs/SECURITY.md) for the threat model and v2.0 isolation plan.

- Loopback binding and bearer-token authentication limit the server to local clients with the token. The token is a local access credential; do not share it publicly.
- File APIs enforce an app-private sandbox path boundary. This does not constrain Python code.
- Dynamic Python is currently executed by Chaquopy inside the application process. The approval dialog is a consent gate, not an OS sandbox. Python code may be able to access app-process capabilities, including files and network access available to the app. Do not execute untrusted code.
- Coroutine timeouts are not OS-enforced process isolation and cannot guarantee termination of hostile or non-cooperative Python code.
- M4 (OS-enforced Python isolation) is not implemented. An Android isolated-process service cannot simply reuse the current Chaquopy runtime: its isolated UID cannot freely access the app-private extracted Python runtime. A separate worker/package and carefully designed IPC boundary are required; claiming this implementation is isolated would be inaccurate.
- M5 (install_binary_tool / jq) is not implemented. A current, authoritative package artifact and matching dependency hashes have not been pinned and independently verified in this source-only work. The app therefore does not download or execute third-party binaries.
- MCP Streamable HTTP features beyond the implemented JSON-RPC POST flow (notably GET/SSE) are not claimed.
- The Android emulator smoke test (M1) and real-device validation (M7) are deferred. The instrumentation tests and local script still require execution before release.

## Project status

M2, M3, M6 and M8 source changes are present. M4 and M5 skeletons are present but are not functionally complete. M9 signing configuration is present, but a private keystore and signing credentials must be supplied by the owner. M1 and M7 are intentionally deferred. No tests or build have been run as part of this source-only work. Do not execute untrusted Python or install binaries through the incomplete skeletons.


## HTTP client tools (M25)

The MCP server exposes `http_request`, `http_download`, `http_upload`, `http_set_cookie`, `http_clear_cookies`, `http_set_proxy`, `http_clear_proxy`, `http_get_user_agent`, and `http_set_user_agent`.

Example `tools/call` arguments for a public HTTPS GET:

```json
{"name":"http_request","arguments":{"url":"https://example.org/","method":"GET","timeout":20}}
```

Private, loopback, link-local, and selected reserved IP ranges are blocked by default, redirects are checked again, response bodies are limited to 10 MB, and downloads are limited to 500 MB. Proxy use requires explicit `allow_private=true` because the app cannot verify how a remote proxy resolves destination addresses. Only use a proxy you trust. HTTP tools have not yet been validated against live endpoints.


## Binary package tools (M26)

The MCP server now exposes `install_binary_tool` for the Termux aarch64 package index and `install_binary_from_url` for HTTPS artifacts with a mandatory SHA-256. Installation requires an on-device approval dialog. A successful executable is registered as `binary_<name>`; invoke it with an `arguments` string array, never a shell command.

This implementation is ARM64-only and uses the Termux main repository metadata. It is not a universal Android/Linux package manager. Package dependency alternatives, package signatures, symlink-heavy packages, and non-Termux ABI compatibility are not fully handled. Packages such as ffmpeg and ImageMagick require device-specific verification before being considered supported.


## Alpine Python runtime (M27)

Dynamic tools may select `language: "python-alpine"`. The first use downloads the Termux ARM64 PRoot package and its declared dependencies, then downloads the pinned Alpine 3.23.8 aarch64 minirootfs from the official Alpine CDN. The rootfs checksum is read from Alpine's published `.sha256` file and verified before extraction. Python, pip, and certificates are installed with Alpine `apk`; packages are installed into a virtual environment through `install_python_package`.

**Important security limitation:** PRoot is a userspace filesystem namespace, not a security sandbox. It shares the Android app UID, kernel and host network. It does not guarantee protection of app-private data or prevent all host access. The runtime is a convenience/compatibility environment only; do not execute untrusted code in it.
