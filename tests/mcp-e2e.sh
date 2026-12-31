#!/usr/bin/env bash
set -euo pipefail

BASE_URL="${MCP_URL:-${MCP_BASE_URL:-http://127.0.0.1:8765}}"
: "${MCP_TOKEN:?Set MCP_TOKEN to the Bearer token displayed by the app}"
AUTH=(-H "Authorization: Bearer ${MCP_TOKEN}" -H "Content-Type: application/json")

rpc() {
  local payload="$1"
  curl --fail --silent --show-error "${AUTH[@]}" -X POST "${BASE_URL}/mcp" --data "${payload}"
}

extract_text() {
  python3 -c 'import json,sys; d=json.load(sys.stdin); print(d["result"]["content"][0]["text"])'
}

echo "[1/5] initialize"
rpc '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05","capabilities":{},"clientInfo":{"name":"mcp-e2e","version":"1.0"}}}' >/dev/null

echo "[2/5] tools/list"
LIST="$(rpc '{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}')"
python3 -c '
import json,sys
data=json.load(sys.stdin)
names={tool["name"] for tool in data["result"]["tools"]}
required={"exec_command","run_python","read_file","write_file","sql_query","create_tool"}
missing=required-names
if missing: raise SystemExit("Missing built-ins: "+", ".join(sorted(missing)))
print("All six built-in tools are present.")
' <<<"$LIST"

echo "[3/5] create add_numbers (approve the dialog in the app)"
CREATE="$(rpc '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"create_tool","arguments":{"name":"add_numbers","description":"Add two integers","code":"def run(args): return args[\u0027a\u0027] + args[\u0027b\u0027]","test_code":"assert run({\u0027a\u0027:2,\u0027b\u0027:3}) == 5"}}}')"
CREATE_TEXT="$(printf '%s' "$CREATE" | extract_text)"
case "$CREATE_TEXT" in *"Tool activated: add_numbers"*) ;; *) echo "Tool activation failed: $CREATE_TEXT" >&2; exit 1 ;; esac

echo "[4/5] call add_numbers twice"
for pair in '2 3 5' '5 7 12'; do
  read -r a b expected <<<"$pair"
  RESPONSE="$(rpc "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"add_numbers\",\"arguments\":{\"a\":$a,\"b\":$b}}}")"
  ACTUAL="$(printf '%s' "$RESPONSE" | extract_text)"
  [[ "$ACTUAL" == "$expected" ]] || { echo "Expected $expected, got $ACTUAL" >&2; exit 1; }
done

echo "[5/5] health"
HEALTH="$(curl --fail --silent --show-error "${BASE_URL}/health")"
[[ "$HEALTH" == "ok" ]] || { echo "Unexpected health response: $HEALTH" >&2; exit 1; }

echo "MCP end-to-end checks passed."
