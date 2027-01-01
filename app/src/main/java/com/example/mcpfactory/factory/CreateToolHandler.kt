package com.example.mcpfactory.factory

import com.example.mcpfactory.runtime.ToolRuntime
import com.example.mcpfactory.tools.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class CreateToolHandler(private val registry:ToolRegistry,private val runtimes:Map<String,ToolRuntime>,private val approval:(String,String)->Boolean) {
 fun create(a:JsonObject):String {
  val name=a["name"]?.jsonPrimitive?.content?:error("name required")
  require(name.matches(Regex("[a-z][a-z0-9_]{1,63}"))&&name!="create_tool"){"Invalid tool name"}
  if(registry.getToolByName(name)!=null){registry.audit("reject","duplicate name=$name");return "Tool rejected: name already exists"}
  val description=a["description"]?.jsonPrimitive?.content?:error("description required")
  val code=a["code"]?.jsonPrimitive?.content?:error("code required")
  val testCode=a["test_code"]?.jsonPrimitive?.content?:error("test_code required")
  val requested=a["language"]?.jsonPrimitive?.content?.lowercase()?: "python"
  val language=if(requested=="js")"javascript" else requested
  val schema=a["inputSchema"]?.toString()?: """{"type":"object","properties":{}}"""
  if(code.isBlank()){
   registry.save(ToolRecord(name,description,schema,code,ToolState.REJECTED,"code must not be empty",language=language))
   return "Tool rejected: code must not be empty"
  }
  val runtime=runtimes[language]?:run{
   registry.save(ToolRecord(name,description,schema,code,ToolState.REJECTED,"Unsupported language: $requested",language=requested))
   registry.audit("reject","name=$name unsupported_language=$requested")
   return "Tool rejected: unsupported language '$requested'. Supported: python, python-alpine, javascript, shell"
  }
  if(!approval(name,"$description (language=$language)")){
   registry.save(ToolRecord(name,description,schema,code,ToolState.REJECTED,"User denied activation",language=language))
   return "Tool rejected: user denied activation"
  }
  registry.save(ToolRecord(name,description,schema,code,ToolState.DRAFT,language=language))
  registry.save(ToolRecord(name,description,schema,code,ToolState.TESTING,language=language))
  return try{
   val executor=Executors.newSingleThreadExecutor{r->Thread(r,"mcp-tool-test").apply{isDaemon=true}}
   val passed=try{executor.submit<Boolean>{runtime.test(code,testCode)}.get(30,TimeUnit.SECONDS)}catch(_:java.util.concurrent.TimeoutException){throw TimeoutException("Tool test exceeded 30 seconds")}finally{executor.shutdownNow()}
   check(passed){"Test failed for language=$language"}
   registry.audit("test_passed","name=$name language=$language")
   registry.save(ToolRecord(name,description,schema,code,ToolState.VERIFIED,language=language))
   registry.save(ToolRecord(name,description,schema,code,ToolState.ACTIVE,language=language))
   "Tool activated: $name ($language)"
  }catch(e:Exception){
   val cause=e.cause?:e
   val msg=cause.javaClass.simpleName+": "+(cause.message?: "test failed")
   registry.save(ToolRecord(name,description,schema,code,ToolState.REJECTED,msg,language))
   registry.audit("reject","name=$name reason="+msg.take(500))
   "Tool rejected: $msg"
  }
 }
}
