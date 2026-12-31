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
class EndToEndTest {
 @Test fun pythonAndJavaScriptActivateAndCallAndFailureIsHidden() {
  val c=ApplicationProvider.getApplicationContext<Context>();val r=ToolRegistry(c)
  val py=PythonRuntime(c);val js=JavaScriptRuntime();val sh=ShellRuntime()
  val map=mapOf("python" to py,"javascript" to js,"shell" to sh)
  val f=CreateToolHandler(r,map){_,_->true};val builtins=BuiltinTools(c,r,map,AndroidTools(c,r){_,_->true}){_,_->true}
  f.create(buildJsonObject{put("name","e2e_py_tool");put("description","python e2e");put("code","def run(args): return 5");put("test_code","assert run({}) == 5")})
  f.create(buildJsonObject{put("name","e2e_js_tool");put("description","javascript e2e");put("language","javascript");put("code","function run(args){return 5;}");put("test_code","if(run({})!==5) throw new Error('wrong');")})
  f.create(buildJsonObject{put("name","e2e_bad_tool");put("description","reject");put("code","def run(args): return 1");put("test_code","assert run({}) == 2")})
  assertEquals("5",builtins.call("e2e_py_tool",buildJsonObject{}))
  assertEquals("5",builtins.call("e2e_js_tool",buildJsonObject{}))
  assertEquals(ToolState.REJECTED,r.getToolByName("e2e_bad_tool")?.state)
  assertFalse(r.activeTools().any{it.name=="e2e_bad_tool"})
  r.close()
 }
}