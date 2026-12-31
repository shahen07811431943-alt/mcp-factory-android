# MCP Tool Factory Android v1.0.0

Experimental source candidate. Build, runtime, and device validation are still pending.

An Android application that hosts an MCP server and exposes built-in and user-created tools to compatible MCP clients. The Android device hosts the tools; the AI model remains in the external client or cloud service.

## Quick start

1. Build with JDK 17, Android SDK 35, Python 3.12, and Gradle 8.9: `gradle --no-daemon assembleDebug`.
2. Install and open the APK. Press **Start MCP Server + Auto-Tunnel**.
3. Wait for the temporary HTTPS URL, then press **Copy MCP URL + Token**.
4. Configure a remote MCP client that supports HTTP JSON-RPC and a Bearer Authorization header.

The endpoint is `https://<temporary-host>.trycloudflare.com/mcp`. Anyone with both the URL and token can call the tools exposed by the app. Stop the tunnel when finished.

**Client compatibility:** the server implements authenticated JSON-RPC over HTTP POST plus GET /health. It does not claim full MCP Streamable HTTP support (GET/SSE/session behavior), and it has not been validated against Claude Desktop. Some Claude Desktop versions require a remote-MCP connector or bridge; a URL alone is not a universal stdio configuration.

## Implemented source capabilities

- MCP host: Ktor CIO, Bearer authentication, rate limiting, SQLite registry/audit, initialize, ping, tools/list, tools/call, GET /health.
- Core tools: `exec_command`, `run_python`, `read_file`, `write_file`, `sql_query`, `create_tool`.
- Android tools: `send_notification`, `get_device_info`, `list_installed_apps`, `vibrate`, `read_clipboard`, `write_clipboard`, `send_sms`.
- HTTP tools: `http_request`, `http_download`, `http_upload`, cookie/proxy/User-Agent configuration.
- Install tools: `install_binary_tool`, `install_binary_from_url`, `install_python_package`.
- Runtimes: Chaquopy Python, Rhino JavaScript, restricted Shell, optional Alpine/PRoot Python.
- Cloudflare Quick Tunnel with a pinned ARM64 executable and SHA-256 verification.

## HTTP and binaries

HTTP tools block private/local destinations by default and check redirects. Response bodies are limited to 10 MB; download/upload maximums are configured at 500 MB. Large transfers currently buffer in memory, so the maximum is not a guarantee of safe memory use.

Binary installation is limited to Termux ARM64 packages or HTTPS artifacts with a supplied SHA-256 and requires on-device approval. This is not a universal package manager. jq, curl, ffmpeg, and ImageMagick have not been validated on a device.

## Cloudflare Quick Tunnel

The app downloads the official Cloudflare `cloudflared` Linux ARM64 executable on first use from the Cloudflare releases page. Release 2026.12.1 is pinned and its SHA-256 is checked before execution. Quick Tunnel is free and does not require a Cloudflare account; its URL changes after restart.

A Quick Tunnel is public internet exposure. Keep the token private and stop the tunnel when it is not needed.

## PRoot security limitation

PRoot creates a userspace filesystem namespace; it is **not** an OS-enforced security sandbox. It shares the Android app UID, kernel, and host network. It does not guarantee protection of app-private data or prevent all host access. Treat code and binary execution as trusted-code features.

## Build and test

- Debug APK: `gradle --no-daemon assembleDebug`
- Instrumentation: `gradle --no-daemon connectedDebugAndroidTest`
- Local MCP E2E: see `tests/mcp-e2e.sh` and `docs/TESTING.md`.

Test sources have been authored but not executed in this source-only phase. No successful build or device validation is claimed. M1 emulator validation and M7 real-device validation remain deferred.

## Workflows

Both `.github/workflows/build-apk.yml` and `.github/workflows/smoke-test.yml` are configured for `workflow_dispatch` only.

## Documentation

- [Architecture](docs/ARCHITECTURE.md)
- [Testing](docs/TESTING.md)
- [Security](docs/SECURITY.md)
- [External access](docs/EXTERNAL_ACCESS.md)
- [Release notes](docs/RELEASE_NOTES_v1.0.0.md)
- [Changelog](CHANGELOG.md)
- [Contributing](CONTRIBUTING.md)

## Release signing

No keystore or private key is committed. Create one locally and keep it outside Git:

```sh
keytool -genkeypair -v -keystore mcp-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias mcpfactory
```

Set `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` before `gradle --no-daemon assembleRelease`. The GitHub workflow requires the corresponding repository secrets for a signed release.
