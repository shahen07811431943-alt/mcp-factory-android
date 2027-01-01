package com.example.mcpfactory.mcp
import kotlinx.serialization.json.*
object McpProtocol{
 val json=Json{ignoreUnknownKeys=true}
 fun response(id:JsonElement?,result:JsonElement)=buildJsonObject{put("jsonrpc","2.0");if(id!=null)put("id",id);put("result",result)}
 fun error(id:JsonElement?,code:Int,message:String)=buildJsonObject{put("jsonrpc","2.0");if(id!=null)put("id",id);put("error",buildJsonObject{put("code",code);put("message",message)})}
}
