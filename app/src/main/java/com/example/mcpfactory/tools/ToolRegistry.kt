package com.example.mcpfactory.tools

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class AuditEntry(
    val id: Long,
    val event: String,
    val detail: String,
    val createdAt: Long
)

class ToolRegistry(context: Context) : SQLiteOpenHelper(context, "mcp_factory.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE tools(name TEXT PRIMARY KEY,description TEXT NOT NULL,input_schema TEXT NOT NULL,code TEXT NOT NULL,state TEXT NOT NULL,error TEXT)"
        )
        db.execSQL(
            "CREATE TABLE audit_log(id INTEGER PRIMARY KEY AUTOINCREMENT,event TEXT,detail TEXT,created_at INTEGER)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    @Synchronized
    fun save(tool: ToolRecord) {
        val values = ContentValues().apply {
            put("name", tool.name)
            put("description", tool.description)
            put("input_schema", tool.inputSchema)
            put("code", tool.code)
            put("state", tool.state.name)
            put("error", tool.error)
        }
        writableDatabase.insertWithOnConflict("tools", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        audit("state", tool.name + ":" + tool.state.name)
    }

    @Synchronized
    fun activeTools(): List<ToolRecord> = queryTools("SELECT name,description,input_schema,code,state,error FROM tools WHERE state='ACTIVE'")

    @Synchronized
    fun allTools(): List<ToolRecord> =
        queryTools("SELECT name,description,input_schema,code,state,error FROM tools ORDER BY name")

    @Synchronized
    fun findTool(name: String): ToolRecord? =
        queryTools(
            "SELECT name,description,input_schema,code,state,error FROM tools WHERE name=?",
            arrayOf(name)
        ).firstOrNull()

    @Synchronized
    fun disableTool(name: String): Boolean {
        val tool = findTool(name) ?: return false
        save(tool.copy(state = ToolState.DISABLED, error = "Disabled by user"))
        audit("disable", "name=$name")
        return true
    }

    @Synchronized
    fun deleteTool(name: String): Boolean {
        val deleted = writableDatabase.delete("tools", "name=?", arrayOf(name)) > 0
        if (deleted) audit("delete", "name=$name")
        return deleted
    }

    @Synchronized
    fun recentAudit(limit: Int = 100): List<AuditEntry> {
        val safeLimit = limit.coerceIn(1, 100)
        return readableDatabase.rawQuery(
            "SELECT id,event,detail,created_at FROM audit_log ORDER BY id DESC LIMIT ?",
            arrayOf(safeLimit.toString())
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        AuditEntry(
                            cursor.getLong(0),
                            cursor.getString(1) ?: "",
                            cursor.getString(2) ?: "",
                            cursor.getLong(3)
                        )
                    )
                }
            }
        }
    }

    @Synchronized
    fun audit(event: String, detail: String) {
        writableDatabase.execSQL(
            "INSERT INTO audit_log(event,detail,created_at) VALUES(?,?,?)",
            arrayOf(event, detail.take(2000), System.currentTimeMillis())
        )
    }

    private fun queryTools(sql: String, args: Array<String>? = null): List<ToolRecord> =
        readableDatabase.rawQuery(sql, args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ToolRecord(
                            name = cursor.getString(0),
                            description = cursor.getString(1),
                            inputSchema = cursor.getString(2),
                            code = cursor.getString(3),
                            state = ToolState.valueOf(cursor.getString(4)),
                            error = cursor.getString(5)
                        )
                    )
                }
            }
        }
}
