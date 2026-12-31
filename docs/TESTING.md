# Testing

## Local prerequisites

- JDK 17
- Android SDK / platform 35 and build tools
- Android device or emulator for instrumentation tests
- adb, curl, bash and Python 3 for the MCP script

## Build and install

From the repository root:

```sh
gradle --no-daemon assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Open the app and press **Start MCP Server**. Copy the bearer token shown in the UI.

## Run MCP end-to-end checks

For a USB-connected phone:

```sh
adb reverse tcp:8765 tcp:8765
MCP_TOKEN='YOUR_TOKEN' MCP_URL='http://127.0.0.1:8765' bash tests/mcp-e2e.sh
```

For a trusted external tunnel endpoint, set MCP_URL to its base URL. See EXTERNAL_ACCESS.md. Do not expose the bearer token in shell history or logs.

## Instrumentation tests currently present

- `BuiltinToolsTest.kt`: built-in tool tests.
- `CreateToolFlowTest.kt`: Python tool creation, dict access and rejection.
- `SandboxedPythonRuntimeTest.kt`: incomplete linker64 skeleton behavior.
- `BinaryInstallerTest.kt`: SHA-256 mismatch rejection.
- `JavaScriptRuntimeTest.kt`: Rhino function execution.
- `ShellRuntimeTest.kt`: restricted echo/list behavior.
- `AndroidToolsTest.kt`: not yet present; platform helper tests remain to be added.

## Important validation status

These test sources have not been run in this source-only phase. The runtime integration and platform-tool registration are incomplete. A successful build and passing instrumentation run are required before release. M1 emulator smoke and M7 real-device checks are intentionally deferred.
