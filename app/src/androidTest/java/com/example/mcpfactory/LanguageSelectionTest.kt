package com.example.mcpfactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.example.mcpfactory.factory.CreateToolHandler
import com.example.mcpfactory.runtime.*
import com.example.mcpfactory.tools.*
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class LanguageSelectionTest {
 @Test fun javascriptIsPersistedAndCallable() {
  val c=ApplicationProvider.getApplicationContext<Context>();val r=ToolRegistry(c)
  val runtimes=mapOf("python" to PythonRuntime(c),"javascript" to JavaScriptRuntime(),"shell" to ShellRuntime())
  val f=CreateToolHandler(r,runtimes){_,_->true}
  f.create(buildJsonObject{put("name","js_sum_tool");put("description","sum");put("language","js");put("code","function run(args){return args.a+args.b;}");put("test_code","if(run({a:2,b:3})!==5) throw new Error('expected 5');")})
  assertEquals(ToolState.ACTIVE,r.getToolByName("js_sum_tool")?.state)
  assertEquals("javascript",r.getToolByName("js_sum_tool")?.language)
  assertEquals("5",runtimes.getValue("javascript").run(r.getToolByName("js_sum_tool")!!.code,"""{"a":2,"b":3}"""))
  r.close()
 }
}