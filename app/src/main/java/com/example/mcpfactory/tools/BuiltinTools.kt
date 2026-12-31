package com.example.mcpfactory.tools
import android.content.Context
import com.example.mcpfactory.runtime.PythonRuntime
import kotlinx.serialization.json.*
import java.io.File
class BuiltinTools(c:Context,private val registry:ToolRegistry,private val python:PythonRuntime){
 private val root=File(c.filesDir,"sandbox").apply{mkdirs()}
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
