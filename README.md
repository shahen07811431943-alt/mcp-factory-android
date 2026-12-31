# MCP Tool Factory Android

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

## Security status and limitations

- Loopback binding and bearer-token authentication limit the server to local clients with the token. The token is a local access credential; do not share it publicly.
- File APIs enforce an app-private sandbox path boundary. This does not constrain Python code.
- Dynamic Python is currently executed by Chaquopy inside the application process. The approval dialog is a consent gate, not an OS sandbox. Python code may be able to access app-process capabilities, including files and network access available to the app. Do not execute untrusted code.
- Coroutine timeouts are not OS-enforced process isolation and cannot guarantee termination of hostile or non-cooperative Python code.
- M4 (OS-enforced Python isolation) is not implemented. An Android isolated-process service cannot simply reuse the current Chaquopy runtime: its isolated UID cannot freely access the app-private extracted Python runtime. A separate worker/package and carefully designed IPC boundary are required; claiming this implementation is isolated would be inaccurate.
- M5 (install_binary_tool / jq) is not implemented. A current, authoritative package artifact and matching dependency hashes have not been pinned and independently verified in this source-only work. The app therefore does not download or execute third-party binaries.
- MCP Streamable HTTP features beyond the implemented JSON-RPC POST flow (notably GET/SSE) are not claimed.
- The Android emulator smoke test (M1) and real-device validation (M7) are deferred. The instrumentation tests and local script still require execution before release.

## Project status

M2, M3, M6, M8, and the source configuration for M9 have been added or updated. M1 and M7 are intentionally deferred. M4 and M5 remain unresolved for the security and provenance reasons above. M10 documentation is updated, but the project is not yet ready for a release build or untrusted-code use until the unresolved work and source-level issues are addressed and the tests are run.
