package com.example.mcpfactory.tools

enum class ToolState { DRAFT, TESTING, VERIFIED, ACTIVE, REJECTED, DISABLED }

data class ToolRecord(
    val name: String,
    val description: String,
    val inputSchema: String,
    val code: String,
    val state: ToolState,
    val error: String? = null,
    val language: String = "python",
    val executablePath: String? = null
)
