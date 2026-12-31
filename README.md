# MCP Tool Factory Android

Android/Kotlin MCP server listening on loopback `127.0.0.1:8765`, built with Jetpack Compose, Ktor CIO, Chaquopy Python 3.12, SQLite and kotlinx.serialization.

## Build
JDK 17 and Android SDK 35 are required. CI installs Gradle 8.9 and Python 3.12, then runs `gradle --no-daemon assembleDebug`. GitHub Actions uploads `app-debug.apk`.

## Protocol and tools
`GET /health`; authenticated `POST /mcp` with `Authorization: Bearer <token>`. Supports initialize, ping, tools/list, tools/call and notification acknowledgements. Only ACTIVE tools are listed. Built-ins: exec_command (pwd/list_files allowlist), run_python, read_file, write_file, sql_query (currently SELECT-only validation; execution is not yet implemented), create_tool.

Dynamic Python tools must define `run(args)`; `args` is a Python dictionary decoded from the JSON `tools/call` arguments. For example, `def run(args): return args['a'] + args['b']`. Dynamic tools are executed in a fresh Python module namespace.

## Security limitations
Loopback binding, random 256-bit bearer token with constant-time comparison, canonicalized filesDir/sandbox paths, no Root/Shizuku, and SHA-256 verification helpers for optional binaries. No binary is downloaded or installed by this version.

**Critical:** Chaquopy runs Python inside the app process. A coroutine timeout is not an OS-enforced sandbox and cannot reliably terminate hostile/non-cooperative code. Do not execute untrusted code. Strong isolation requires a separate OS-enforced worker. The cloud AI model is a separate MCP client, not embedded in this app.
