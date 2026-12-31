package com.example.mcpfactory.tools
import android.content.Context
import com.example.mcpfactory.runtime.PythonRuntime
import kotlinx.serialization.json.*
import java.io.File

private val McpFactoryJson=Json
class BuiltinTools(c:Context,private val registry:ToolRegistry,private val python:PythonRuntime){
 private val root=File(c.filesDir,"sandbox").apply{mkdirs()}
 fun definitions():JsonArray {
  val specs=listOf(
   Triple("exec_command","Run a restricted command (pwd or list_files).", """{"type":"object","properties":{"command":{"type":"string","enum":["pwd","list_files"]}},"required":["command"]}"""),
   Triple("run_python","Execute Python code in the app process (trusted code only).", """{"type":"object","properties":{"code":{"type":"string"}},"required":["code"]}"""),
   Triple("read_file","Read a UTF-8 file from the private sandbox.", """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""),
   Triple("write_file","Write a UTF-8 file inside the private sandbox.", """{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}"""),
   Triple("sql_query","Validate a read-only SELECT query (execution is not implemented yet).", """{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}"""),
   Triple("create_tool","Test and register a Python tool. Only trusted code is permitted.", """{"type":"object","properties":{"name":{"type":"string"},"description":{"type":"string"},"test_code":{"type":"string"},"inputSchema":{"type":"object"}},"required":["name","description","test_code"]}""")
  )
  return JsonArray(specs.map { (name,description,schema)->buildJsonObject { put("name",name);put("description",description);put("inputSchema",McpFactoryJson.parseToJsonElement(schema)) } })
 }
 fun call(name:String,a:JsonObject):String=when(name){
 "exec_command"->when(a["command"]?.jsonPrimitive?.content){"pwd"->root.absolutePath;"list_files"->root.list()?.joinToString("\n").orEmpty();else->error("Only pwd/list_files allowed")}
 "run_python"->python.run(a["code"]?.jsonPrimitive?.content?:"")
 "read_file"->safe(a["path"]?.jsonPrimitive?.content?:"").readText()
 "write_file"->safe(a["path"]?.jsonPrimitive?.content?:"").apply{parentFile?.mkdirs();writeText(a["content"]?.jsonPrimitive?.content?:"")}.let{"written"}
 "sql_query"->{val q=a["query"]?.jsonPrimitive?.content?:"";require(q.trimStart().startsWith("SELECT",true)&&!q.contains(";")){"Only one SELECT permitted"};"Read-only SQL validation passed"}
 else->{val t=registry.activeTools().firstOrNull{it.name==name}?:error("Unknown/inactive tool");python.run(t.code)}
 }
 private fun safe(p:String):File{require(p.isNotBlank()&&!File(p).isAbsolute);val f=File(root,p).canonicalFile;require(f.path.startsWith(root.canonicalPath+File.separator));return f}
}
