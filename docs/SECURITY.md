# Security model

## Scope
The MCP server runs in the Android application process. It is a trusted-user prototype, not a secure multi-tenant execution environment.

## Threats
Assets include app-private files, bearer token, tool registry, network access, platform capabilities and user communications. Threats include stolen tokens, malformed MCP requests, malicious dynamic code, compromised package artifacts and remote endpoint discovery.

## Current protections
- Default HTTP bind is 127.0.0.1.
- MCP requests require a bearer token.
- File tools canonicalize paths under the app sandbox.
- SQL is restricted to read-only SELECT with a row limit.
- exec_command has a small allowlist.
- Tool activation requires user approval.
- SHA-256 verification exists in the binary installer skeleton.

## Current limitations and risks

### Python
Chaquopy executes inside the app process. Python inherits process file and network capabilities. Coroutine timeouts do not forcibly stop arbitrary Python. Never run untrusted Python.

### JavaScript and Shell
Rhino is in-process and is not an OS sandbox. Shell command restrictions are defense-in-depth only, not process isolation.

### Binary packages
The installer is incomplete. Metadata retrieval alone is not artifact verification. Package signature/provenance, dependency handling, hardened extraction and approval-gated installation remain unfinished.

### Remote access and platform actions
A tunnel increases exposure. Protect the bearer token and prefer private HTTPS access. SMS, notifications, clipboard and vibration require explicit approval and Android permission checks before MCP registration.

## v2.0 isolation plan
OS-enforced isolation is deferred. A future worker should use a separately packaged Android-compatible Python runtime, narrow bounded IPC, dedicated process identity where feasible, per-tool filesystem, network-deny-by-default policy, resource/output limits, forced termination and tests proving app-private secrets and arbitrary network access are inaccessible. PRoot alone is not a strong Android security boundary.

## Recommendations
Only activate reviewed code. Keep loopback binding. Never share the token. Regenerate it after disclosure. Do not install unverified binaries. Treat this release as experimental until isolation and platform permission flows are complete.


## Cloudflare Quick Tunnel exposure

The Quick Tunnel forwards public HTTPS traffic to the app's loopback MCP endpoint. HTTPS protects transport to Cloudflare, but it does not make the endpoint private: possession of the temporary hostname and bearer token grants the same MCP capabilities as a local authenticated client. The app displays an explicit warning and uses a loopback upstream. Stop the tunnel when it is not needed. The cloudflared ARM64 executable is pinned to release 2026.12.1 and SHA-256 verified before execution. This checksum verifies artifact integrity against the pinned release digest; it is not a substitute for reviewing Cloudflare's release process.


## HTTP client restrictions

HTTP tools accept HTTP and HTTPS only. DNS results are checked against local/private/reserved address ranges before requests and on redirects. The OkHttp DNS resolver repeats the address check at connection time. Request and response limits are 10 MB; downloads and uploads are capped at 500 MB. Proxy use is disabled by the SSRF guard unless `allow_private=true` is explicitly set, because remote proxies may resolve hosts outside the device. Cookies and proxy configuration are stored in app-private SharedPreferences. These controls reduce SSRF exposure but are not a substitute for a dedicated network egress policy.


## Binary installation

Binary installation is approval-gated, limited to ARM64 Termux packages, and checks each package's SHA-256 from the package index before extraction. External URL installation requires HTTPS and a caller-supplied SHA-256. Extracted files are restricted to executable and shared-library paths; symlinks are not installed. This is not a complete package manager: package signatures, all dependency alternatives, package conflicts, ABI portability, and all package layouts are not covered. Executables run in the app process context through linker64 and are not sandboxed. Do not install packages from untrusted sources.


## PRoot / Alpine Python

The `python-alpine` runtime provides an Alpine userspace root filesystem and a Python virtual environment through Termux PRoot. It does not create OS-enforced isolation. The PRoot process retains the Android application's UID and host kernel/network access; the absence of explicit bind mounts is not proof that app-private files are inaccessible. Do not use it as a security boundary or run untrusted code. Strong isolation requires a separate Android process identity or another OS-enforced sandbox, bounded IPC, network policy and resource controls.
