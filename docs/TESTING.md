# Testing

## Build

Requirements: JDK 17, Android SDK/platform 35, build tools 35.0.0, Python 3.12, and Gradle 8.9.

```sh
gradle --no-daemon assembleDebug
```

## Instrumentation

```sh
gradle --no-daemon connectedDebugAndroidTest
```

### Test source inventory

There are 21 instrumentation test source files:

- `AndroidToolsMCPTest.kt`
- `BinaryInstallerTest.kt`
- `BuiltinToolsTest.kt`
- `CreateToolFlowTest.kt`
- `EndToEndTest.kt`
- `ErrorHandlingTest.kt`
- `HostConfigTest.kt`
- `JavaScriptRuntimeTest.kt`
- `LanguageMatrixTest.kt`
- `LanguageSelectionTest.kt`
- `PythonPathStillWorksTest.kt`
- `SandboxedPythonRuntimeTest.kt`
- `ShellRuntimeTest.kt`
- `SmokeTest.kt`
- `SmsPermissionTest.kt`
- `ToolSecurityTest.kt`
- `UnknownLanguageTest.kt`
- `TunnelManagerTest.kt`
- `HttpToolsTest.kt`
- `BinaryInstallTest.kt`
- `PRootRuntimeTest.kt`

These are test sources, not passing test results. Some older tests may still use constructors that need reconciliation with current APIs.

## MCP HTTP end-to-end

With the app running on a connected phone:

```sh
adb reverse tcp:8765 tcp:8765
MCP_TOKEN='YOUR_TOKEN' MCP_URL='http://127.0.0.1:8765' bash tests/mcp-e2e.sh
```

The script exercises initialize, tools/list, create_tool, tools/call, and /health. It has not been executed.

## M24–M27 integration tests still required

- Tunnel: download, SHA-256 verification, startup URL, timeout, stop/restart.
- HTTP: mock-server GET/POST, headers, cookies, redirects, SSRF/DNS cases, proxy auth, streaming and limits.
- Binaries: install jq/curl/ffmpeg/ImageMagick on ARM64, resolve dependencies, verify and invoke.
- PRoot: download/extract, run Python, pip install, and lifecycle on ARM64. PRoot is not a security sandbox.
- Android tools: test all seven platform tools and permission/foreground requirements.
- MCP client: validate each intended client. Full Streamable HTTP GET/SSE behavior is not claimed.

## Deferred validation

M1 emulator validation and M7 real-device validation remain deferred. No Gradle build, instrumentation test, emulator test, real-device test, or GitHub Actions workflow has been run during these changes.
