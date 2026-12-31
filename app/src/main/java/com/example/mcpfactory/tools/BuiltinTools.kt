package com.example.mcpfactory.tools

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import com.example.mcpfactory.runtime.PythonRuntime
import kotlinx.serialization.json.*
import java.io.File

private val McpFactoryJson = Json

class BuiltinTools(c: Context, private val registry: ToolRegistry, private val python: PythonRuntime) {
    private val root = File(c.filesDir, "sandbox").apply { mkdirs() }
    private val databasePath = c.getDatabasePath("mcp_factory.db").absolutePath

    fun definitions(): JsonArray {
        val specs = listOf(
            Triple("exec_command", "Run restricted commands inside the private sandbox.", """{"type":"object","properties":{"command":{"type":"string","enum":["pwd","ls","cat","echo","uname"]},"path":{"type":"string"},"text":{"type":"string"}},"required":["command"]}"""),
            Triple("run_python", "Execute Python code in the app process (trusted code only).", """{"type":"object","properties":{"code":{"type":"string"}},"required":["code"]}"""),
            Triple("read_file", "Read a UTF-8 file from the private sandbox.", """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""),
            Triple("write_file", "Write a UTF-8 file inside the private sandbox.", """{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}"""),
            Triple("sql_query", "Execute one read-only SELECT against mcp_factory.db and return JSON rows.", """{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}"""),
            Triple("create_tool", "Test and register a Python tool. User approval is required before activation.", """{"type":"object","properties":{"name":{"type":"string"},"description":{"type":"string"},"test_code":{"type":"string"},"inputSchema":{"type":"object"}},"required":["name","description","test_code"]}""")
        )
        return JsonArray(specs.map { (name, description, schema) ->
            buildJsonObject {
                put("name", name)
                put("description", description)
                put("inputSchema", McpFactoryJson.parseToJsonElement(schema))
            }
        })
    }

    fun call(name: String, a: JsonObject): String = when (name) {
        "exec_command" -> when (a["command"]?.jsonPrimitive?.content) {
            "pwd" -> root.canonicalPath
            "ls" -> root.list()?.sorted()?.joinToString("\\n").orEmpty()
            "cat" -> safe(a["path"]?.jsonPrimitive?.content ?: "").readText(Charsets.UTF_8)
            "echo" -> a["text"]?.jsonPrimitive?.content.orEmpty()
            "uname" -> "Android"
            else -> error("Command is not allowed")
        }
        "run_python" -> python.run(a["code"]?.jsonPrimitive?.content ?: "")
        "read_file" -> safe(a["path"]?.jsonPrimitive?.content ?: "").readText(Charsets.UTF_8)
        "write_file" -> safe(a["path"]?.jsonPrimitive?.content ?: "").apply {
            parentFile?.mkdirs()
            writeText(a["content"]?.jsonPrimitive?.content ?: "", Charsets.UTF_8)
        }.let { "written" }
        "sql_query" -> executeReadOnlySelect(a["query"]?.jsonPrimitive?.content ?: "")
        else -> {
            val t = registry.activeTools().firstOrNull { it.name == name } ?: error("Unknown/inactive tool")
            python.runTool(t.code, a.toString())
        }
    }

    private fun executeReadOnlySelect(raw: String): String {
        require(!raw.contains('\\u2028') && !raw.contains('\\u2029')) { "Unicode line separators are not permitted" }
        val query = raw.trim()
        require(query.isNotEmpty() && query.length <= 10000) { "Query is empty or too long" }
        require(query.startsWith("SELECT", ignoreCase = true)) { "Only SELECT statements are permitted" }
        require(!query.contains(';') && !query.contains("--") && !query.contains("/*") && !query.contains("*/")) {
            "Multiple statements and SQL comments are not permitted"
        }
        require(!query.contains('\u2028') && !query.contains('\u2029')) { "Unicode line separators are not permitted" }
        require(!Regex("\\b(PRAGMA|ATTACH|DETACH|INSERT|UPDATE|DELETE|REPLACE|CREATE|DROP|ALTER|VACUUM)\\b", RegexOption.IGNORE_CASE).containsMatchIn(query)) {
            "Non-read-only SQL operation detected"
        }
        val dbFile = File(databasePath)
        require(dbFile.isFile) { "Factory database does not exist yet" }
        val rows = buildJsonArray {
            SQLiteDatabase.openDatabase(databasePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery(query, null).use { cursor ->
                    var count = 0
                    while (cursor.moveToNext()) {
                        require(count < 500) { "Result exceeds the 500-row limit" }
                        add(cursorRow(cursor))
                        count++
                    }
                }
            }
        }
        registry.audit("sql_query", "SELECT rows=" + rows.size)
        return rows.toString()
    }

    private fun cursorRow(cursor: Cursor): JsonObject = buildJsonObject {
        for (i in 0 until cursor.columnCount) {
            val value: JsonElement = when (cursor.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> JsonNull
                Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(cursor.getLong(i))
                Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(cursor.getDouble(i))
                Cursor.FIELD_TYPE_BLOB -> JsonPrimitive(Base64.encodeToString(cursor.getBlob(i), Base64.NO_WRAP))
                else -> JsonPrimitive(cursor.getString(i))
            }
            put(cursor.getColumnName(i), value)
        }
    }

    private fun safe(p: String): File {
        require(p.isNotBlank() && !File(p).isAbsolute)
        val f = File(root, p).canonicalFile
        require(f.path.startsWith(root.canonicalPath + File.separator))
        return f
    }
}
