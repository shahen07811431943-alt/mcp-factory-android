# Architecture

## Components

- **MainActivity**: starts/stops the local server, displays the bearer token and manages the current tools/audit/settings UI.
- **McpServer**: Ktor CIO HTTP server, JSON-RPC request handling, bearer authentication and rate limiting.
- **BuiltinTools**: built-in command, file, SQL and Python tool dispatch.
- **ToolRegistry**: SQLite-backed tool records and audit events.
- **CreateToolHandler**: approval, test and activation lifecycle for dynamic tools.
- **Runtime layer**: Chaquopy Python runtime, Rhino JavaScript runtime, restricted shell runtime and an incomplete linker64 sandbox skeleton.
- **Binary installer**: Termux metadata/SHA-256 skeleton; installation is not complete.

## Request flow

```text
MCP client
   |
   v
Ktor MCP endpoint
   |
   +--> bearer authentication / rate limit
   |
   v
tools/list or tools/call
   |
   +--> BuiltinTools
   |       |
   |       +--> file / SQL / restricted command / platform helpers
   |       +--> runtime dispatch (where wired)
   |
   +--> CreateToolHandler
           |
           +--> user approval
           +--> runtime test
           +--> ToolRegistry state + audit
           +--> ACTIVE or REJECTED
```

## Tool lifecycle

`DRAFT -> TESTING -> VERIFIED -> ACTIVE`

A failed test or denied approval results in `REJECTED`. Users can disable an active tool, producing `DISABLED`.

## Adding a language

Implement `ToolRuntime` with a stable `language` identifier, bounded `run(code, argsJson)`, and a meaningful `test(code, testCode)`. Then persist the language in tool records, select the runtime during create_tool and tools/call, add schema validation and instrumentation tests. Do not register a runtime as supported until the full create/list/call path is integrated.

## Security boundary

The current Python runtime is in-process. The sandbox runtime is a skeleton. Neither the interface abstraction nor a subprocess command template is proof of isolation. See SECURITY.md.
