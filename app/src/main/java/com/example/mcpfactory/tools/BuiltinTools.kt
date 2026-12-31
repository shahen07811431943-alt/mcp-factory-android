package com.example.mcpfactory.tools

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import com.example.mcpfactory.runtime.ToolRuntime
import kotlinx.serialization.json.*
import java.io.File

private val McpFactoryJson=Json
class BuiltinTools(c:Context,private val registry:ToolRegistry,private val runtimes:Map<String,ToolRuntime>,private val androidTools:AndroidTools,approval:(String,String)->Boolean) {
 private val httpTools = HttpTools(c)
 private val binaryTools = BinaryTools(c,registry,approval)
 private val root=File(c.filesDir,"sandbox").apply{mkdirs()}
 private val databasePath=c.getDatabasePath("mcp_factory.db").absolutePath
 fun definitions():JsonArray {
  val specs=listOf(
   Triple("exec_command","Run restricted commands inside the private sandbox.", """{"type":"object","properties":{"command":{"type":"string","enum":["pwd","ls","cat","echo","uname"]},"path":{"type":"string"},"text":{"type":"string"}},"required":["command"]}"""),
   Triple("run_python","Execute Python code in the app process (trusted code only).", """{"type":"object","properties":{"code":{"type":"string"}},"required":["code"]}"""),
   Triple("read_file","Read a UTF-8 file from the private sandbox.", """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""),
   Triple("write_file","Write a UTF-8 file inside the private sandbox.", """{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}"""),
   Triple("sql_query","Execute one read-only SELECT against mcp_factory.db.", """{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}"""),
   Triple("create_tool","Create a tested Python, JavaScript or restricted Shell tool.", """{"type":"object","properties":{"name":{"type":"string"},"description":{"type":"string"},"language":{"type":"string","enum":["python","javascript","js","shell","python-alpine"]},"code":{"type":"string"},"test_code":{"type":"string"},"inputSchema":{"type":"object"}},"required":["name","description","code","test_code"]}"""),
   Triple("http_request","Make an HTTP request to a public HTTP(S) endpoint. Private network destinations are blocked by default.", """{"type":"object","properties":{"url":{"type":"string"},"method":{"type":"string","enum":["GET","POST","PUT","DELETE","PATCH","HEAD"]},"headers":{"type":"object"},"body":{"type":"string"},"body_base64":{"type":"string"},"cookies":{"type":"string"},"timeout":{"type":"integer"},"follow_redirects":{"type":"boolean"},"allow_private":{"type":"boolean"},"user_agent":{"type":"string"}},"required":["url"]}"""),
   Triple("http_download","Download a public HTTP(S) resource into the private sandbox (max 500 MB).", """{"type":"object","properties":{"url":{"type":"string"},"path":{"type":"string"},"headers":{"type":"object"},"sha256":{"type":"string"},"timeout":{"type":"integer"}},"required":["url","path"]}"""),
   Triple("http_upload","Upload a sandbox file using PUT or POST.", """{"type":"object","properties":{"url":{"type":"string"},"path":{"type":"string"},"method":{"type":"string","enum":["PUT","POST"]},"headers":{"type":"object"}},"required":["url","path"]}"""),
   Triple("http_set_cookie","Store a cookie for a domain.", """{"type":"object","properties":{"name":{"type":"string"},"value":{"type":"string"},"domain":{"type":"string"},"path":{"type":"string"}},"required":["name","value","domain"]}"""),
   Triple("http_clear_cookies","Clear stored cookies, optionally for one domain.", """{"type":"object","properties":{"domain":{"type":"string"}}}"""),
   Triple("http_set_proxy","Configure an HTTP or SOCKS5 proxy for subsequent requests.", """{"type":"object","properties":{"proxy_url":{"type":"string"}},"required":["proxy_url"]}"""),
   Triple("http_clear_proxy","Remove the configured HTTP proxy.", """{"type":"object","properties":{}}"""),
   Triple("http_get_user_agent","Return the configured HTTP User-Agent.", """{"type":"object","properties":{}}"""),
   Triple("http_set_user_agent","Set the HTTP User-Agent.", """{"type":"object","properties":{"value":{"type":"string"}},"required":["value"]}"""),
   Triple("install_binary_tool","Install a Termux ARM64 package and register its executable as an MCP tool after user approval.", """{"type":"object","properties":{"package_name":{"type":"string"}},"required":["package_name"]}"""),
   Triple("install_binary_from_url","Install an HTTPS binary/archive after mandatory SHA-256 verification and user approval.", """{"type":"object","properties":{"url":{"type":"string"},"name":{"type":"string"},"sha256":{"type":"string"}},"required":["url","name","sha256"]}"""),
   Triple("install_python_package","Install a Python package into the Alpine PRoot virtual environment.", """{"type":"object","properties":{"package":{"type":"string"},"version":{"type":"string"}},"required":["package"]}"""),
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
  "run_python"->runtimes.getValue("python").run(a["code"]?.jsonPrimitive?.content?: "","{}")
  "http_request","http_download","http_upload","http_set_cookie","http_clear_cookies","http_set_proxy","http_clear_proxy","http_get_user_agent","http_set_user_agent"->httpTools.call(name,a)
  "install_binary_tool"->binaryTools.installBinary(a["package_name"]?.jsonPrimitive?.content?:error("Missing package_name"))
  "install_binary_from_url"->binaryTools.installFromUrl(a["url"]?.jsonPrimitive?.content?:error("Missing url"),a["name"]?.jsonPrimitive?.content?:error("Missing name"),a["sha256"]?.jsonPrimitive?.content?:error("Missing sha256"))
  "install_python_package"->(runtimes["python-alpine"] as? com.example.mcpfactory.runtime.PRootRuntime ?: error("Alpine runtime unavailable")).pipInstall(a["package"]?.jsonPrimitive?.content?:error("Missing package"),a["version"]?.jsonPrimitive?.contentOrNull.orEmpty())
  "send_notification"->androidTools.sendNotification(a["title"]?.jsonPrimitive?.content?: "",a["body"]?.jsonPrimitive?.content?: "")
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
   if(t.language=="binary") binaryTools.run(t,a) else {
    val rt=runtimes[t.language]?:error("Unsupported stored runtime language")
    rt.run(t.code,a.toString())
   }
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
