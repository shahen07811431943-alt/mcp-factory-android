# External access

## Automatic Cloudflare Quick Tunnel

The app includes an Auto-Tunnel control. On first use it downloads the Cloudflare Linux ARM64 `cloudflared` executable from the official release repository, verifies the pinned SHA-256, and stores it in app-private storage.

1. Open MCP Tool Factory.
2. Press **Start MCP Server + Auto-Tunnel**.
3. Wait for the `https://<name>.trycloudflare.com` URL.
4. Press **Copy MCP URL + Token**.
5. Configure a remote MCP client that supports authenticated HTTP JSON-RPC POST requests.

The endpoint is `https://<name>.trycloudflare.com/mcp`. The temporary URL changes after restart. Quick Tunnel does not require a Cloudflare account.

## Security

A Quick Tunnel is a public endpoint, not a private network. The bearer token is required, but anyone with the token can invoke the tools exposed by the app. Keep both URL and token private, regenerate the token if it is exposed, and stop the tunnel when finished.

The server's upstream listener remains bound to 127.0.0.1 when Auto-Tunnel starts. The tunnel process forwards to that loopback endpoint.

## Client compatibility

The server currently supports authenticated JSON-RPC over HTTP POST and GET /health. It does not claim complete MCP Streamable HTTP GET/SSE/session support. Claude Desktop and other clients have not been validated against this implementation. A compatible remote MCP connector or bridge may be required; do not assume every client accepts a URL and Bearer token directly.

## Private network alternative

For ongoing private access, use a trusted private network solution such as Tailscale with an appropriately configured local reverse proxy/Serve feature. Do not assume a tailnet IP can reach a server bound only to 127.0.0.1 without a forwarding component.
