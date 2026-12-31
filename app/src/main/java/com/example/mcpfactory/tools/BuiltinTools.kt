package com.example.mcpfactory.tools

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import com.example.mcpfactory.runtime.ToolRuntime
import kotlinx.serialization.json.*
import java.io.File

private val McpFactoryJson=Json
class BuiltinTools(c:Context,private val registry:ToolRegistry,private val runtimes:Map<String,ToolRuntime>,private val androidTools:AndroidTools) {
 private val root=File(c.filesDir,"sandbox").apply{mkdirs()}
 private val databasePath=c.getDatabasePath("mcp_factory.db").absolutePath
 fun definitions():JsonArray {
  val specs=listOf(
   Triple("exec_command","Run restricted commands inside the private sandbox.", """{"type":"object","properties":{"command":{"type":"string","enum":["pwd","ls","cat","echo","uname"]},"path":{"type":"string"},"text":{"type":"string"}},"required":["command"]}"""),
   Triple("run_python","Execute Python code in the app process (trusted code only).", """{"type":"object","properties":{"code":{"type":"string"}},"required":["code"]}"""),
   Triple("read_file","Read a UTF-8 file from the private sandbox.", """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""),
   Triple("write_file","Write a UTF-8 file inside the private sandbox.", """{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}"""),
   Triple("sql_query","Execute one read-only SELECT against mcp_factory.db.", """{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}"""),
   Triple("create_tool","Create a tested Python, JavaScript or restricted Shell tool.", """{"type":"object","properties":{"name":{"type":"string"},"description":{"type":"string"},"language":{"type":"string","enum":["python","javascript","js","shell"]},"code":{"type":"string"},"test_code":{"type":"string"},"inputSchema":{"type":"object"}},"required":["name","description","code","test_code"]}"""),
   Triple("send_notification","Post an Android notification.", """{"type":"object","properties":{"title":{"type":"string"},"body":{"type":"string"}},"required":["title","body"]}"""),
   Triple("get_device_info","Read basic Android device information.", """{"type":"object","properties":{}}"""),
   Triple("list_installed_apps","List installed package identifiers.", """{"type":"object","properties":{}}"""),
   Triple("vibrate","Request device vibration.", """{"type":"object","properties":{"milliseconds":{"type":"integer"}},"required":["milliseconds"]}"""),
   Triple("read_clipboard","Read clipboard text while the app is foregrounded.", """{"type":"object","properties":{}}"""),
   Triple("write_clipboard","Write text to the clipboard.", """{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}"""),
   Triple("send_sms","Send an SMS after explicit approval and permission.", """{"type":"object","properties":{"phone":{"type":"string"},"message":{"type":"string"}},"required":["phone","message"]}""")
  )
  return JsonArray(specs.map{(n,d,s)->buildJsonObject{put("name",n);put("description",d);put("inputSchema",McpFactoryJson.parseToJsonElement(s))}})
 }
 fun call(name:String,a:JsonObject):String=when(name){
  "exec_command"->when(a["command"]?.jsonPrimitive?.content){"pwd"->root.canonicalPath;"ls"->root.list()?.sorted()?.joinToString("\n").orEmpty();"cat"->safe(a["path"]?.jsonPrimitive?.content?: "").readText(Charsets.UTF_8);"echo"->a["text"]?.jsonPrimitive?.content.orEmpty();"uname"->"Android";else->error("Command is not allowed")}
  "run_python"->runtimes.getValue("python").run(a["code"]?.jsonPrimitive?.content?: "","{}"),
  "send_notification"->androidTools.sendNotification(a["title"]?.jsonPrimitive?.content?: "",a["body"]?.jsonPrimitive?.content?: ""),
  "get_device_info"->androidTools.getDeviceInfo()
  "list_installed_apps"->androidTools.listInstalledApps()
  "vibrate"->androidTools.vibrate(a["milliseconds"]?.jsonPrimitive?.long?: 0L)
  "read_clipboard"->androidTools.readClipboard()
  "write_clipboard"->androidTools.writeClipboard(a["text"]?.jsonPrimitive?.content?: "")
  "send_sms"->androidTools.sendSms(a["phone"]?.jsonPrimitive?.content?: "",a["message"]?.jsonPrimitive?.content?: "")
  "read_file"->safe(a["path"]?.jsonPrimitive?.content?: "").readText(Charsets.UTF_8)
  "write_file"->safe(a["path"]?.jsonPrimitive?.content?: "").apply{parentFile?.mkdirs();writeText(a["content"]?.jsonPrimitive?.content?: "",Charsets.UTF_8)}.let{"written"}
  "sql_query"->executeReadOnlySelect(a["query"]?.jsonPrimitive?.content?: "")
  else->{
   val t=registry.getToolByName(name)?:error("Unknown tool: $name")
   require(t.state==ToolState.ACTIVE){"Tool is not active: $name"}
   val rt=runtimes[t.language]?:error("Unsupported stored runtime language")
   rt.run(t.code,a.toString())
  }
 }
 private fun executeReadOnlySelect(raw:String):String{
  require(raw.none{it.code==0x2028||it.code==0x2029})
  val q=raw.trim();require(q.isNotEmpty()&&q.length<=10000){"Query is empty or too long"}
  require(q.startsWith("SELECT",true)){"Only SELECT statements are permitted"}
  require(!q.contains(';')&&!q.contains("--")&&!q.contains("/*")&&!q.contains("*/")){"Multiple statements/comments forbidden"}
  require(!Regex("\\b(PRAGMA|ATTACH|DETACH|INSERT|UPDATE|DELETE|REPLACE|CREATE|DROP|ALTER|VACUUM)\\b",RegexOption.IGNORE_CASE).containsMatchIn(q))
  require(File(databasePath).isFile){"Factory database does not exist"}
  val rows=buildJsonArray{SQLiteDatabase.openDatabase(databasePath,null,SQLiteDatabase.OPEN_READONLY).use{db->db.rawQuery(q,null).use{c->var count=0;while(c.moveToNext()){require(count<500){"Result exceeds 500 rows"};add(cursorRow(c));count++}}}}
  registry.audit("sql_query","SELECT rows="+rows.size);return rows.toString()
 }
 private fun cursorRow(c:Cursor):JsonObject=buildJsonObject{for(i in 0 until c.columnCount){
  val v:JsonElement=when(c.getType(i)){Cursor.FIELD_TYPE_NULL->JsonNull;Cursor.FIELD_TYPE_INTEGER->JsonPrimitive(c.getLong(i));Cursor.FIELD_TYPE_FLOAT->JsonPrimitive(c.getDouble(i));Cursor.FIELD_TYPE_BLOB->JsonPrimitive(Base64.encodeToString(c.getBlob(i),Base64.NO_WRAP));else->JsonPrimitive(c.getString(i))}
  put(c.getColumnName(i),v)
 }}
 private fun safe(p:String):File{require(p.isNotBlank()&&!File(p).isAbsolute);val f=File(root,p).canonicalFile;require(f.path.startsWith(root.canonicalPath+File.separator));return f}
}
