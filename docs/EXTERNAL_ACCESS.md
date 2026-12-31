# External access

The MCP server currently binds to `127.0.0.1` only. Keep this default unless you understand the exposure implications. Do not change the bind address to `0.0.0.0` as a convenience workaround: it exposes the HTTP endpoint to reachable network interfaces, and the current service does not provide TLS itself.

## Cloudflare Quick Tunnel (temporary testing)

A Quick Tunnel can forward the phone's loopback service through a temporary public HTTPS hostname. Run a trusted, Android-compatible `cloudflared` build on the phone, then start:

```sh
cloudflared tunnel --url http://127.0.0.1:8765
```

The tool prints a temporary `https://….trycloudflare.com` hostname. Verify reachability with:

```sh
curl https://YOUR-TEMPORARY-HOSTNAME/health
```

The hostname is temporary and can change when the tunnel restarts. Treat it as public: anyone who learns it can reach the endpoint, although MCP requests still require the app's bearer token. Never publish the token or include it in screenshots, logs, or shared shell history. Stop the tunnel when testing ends.

## Tailscale (preferred for private access)

Install Tailscale from its official distribution channel on the phone and the trusted client device, then authenticate both devices to the same tailnet. Use Tailscale's private connectivity and its supported Serve/reverse-proxy feature to expose the phone's loopback MCP endpoint only within that tailnet. Do not assume that a device's 100.x address alone can reach a service bound exclusively to 127.0.0.1; a local reverse proxy/Serve configuration is required.

Configure the MCP client with the private HTTPS endpoint provided by Tailscale Serve and the app's bearer token. Keep device approval and tailnet access restricted to trusted devices.

## Client requests

Use the MCP endpoint URL, not the health URL, for JSON-RPC requests. For example:

```sh
curl -H "Authorization: Bearer $MCP_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{}}' \
  "$MCP_URL/mcp"
```

The local end-to-end script accepts `MCP_URL` as the base URL; use the temporary tunnel or private Serve URL as appropriate.

## Security notes

- Prefer Tailscale for ongoing private access; use Quick Tunnel only for short experiments.
- The bearer token is a credential. Regenerate it if exposed.
- A public tunnel increases attack surface. Only expose the endpoint when necessary.
- The app currently uses bearer authentication but does not terminate TLS itself. Use a trusted HTTPS tunnel/reverse proxy.
- Remote access does not make dynamic Python safe. The current Python runtime executes in the app process and is not OS-isolated.
- The current host setting remains loopback-only. A configurable `0.0.0.0` bind with an explicit confirmation dialog has not been implemented.
