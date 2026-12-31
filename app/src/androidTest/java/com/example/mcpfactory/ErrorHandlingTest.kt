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
class ErrorHandlingTest {
 @Test fun duplicateEmptyLanguageAndEmptyCodeAreRejected() {
  val c=ApplicationProvider.getApplicationContext<Context>();val r=ToolRegistry(c)
  val f=CreateToolHandler(r,mapOf("python" to PythonRuntime(c),"javascript" to JavaScriptRuntime(),"shell" to ShellRuntime())){_,_->true}
  fun args(name:String,language:String="python",code:String="def run(args): return 1")=buildJsonObject{put("name",name);put("description","validation");put("language",language);put("code",code);put("test_code","")}
  f.create(args("error_duplicate"))
  assertTrue(f.create(args("error_duplicate")).contains("already exists"))
  f.create(args("error_empty_lang",language=""))
  assertEquals(ToolState.REJECTED,r.getToolByName("error_empty_lang")?.state)
  f.create(args("error_empty_code",code=""))
  assertEquals(ToolState.REJECTED,r.getToolByName("error_empty_code")?.state)
  r.close()
 }
 @Test fun javascriptTestTimeoutIsRejected() {
  val c=ApplicationProvider.getApplicationContext<Context>();val r=ToolRegistry(c)
  val slow=object:ToolRuntime {
   override val language="javascript"
   override fun run(code:String,argsJson:String)="ok"
   override fun test(code:String,testCode:String):Boolean { Thread.sleep(35_000); return true }
  }
  val f=CreateToolHandler(r,mapOf("python" to PythonRuntime(c),"javascript" to slow,"shell" to ShellRuntime())){_,_->true}
  f.create(buildJsonObject{put("name","error_timeout_tool");put("description","timeout");put("language","javascript");put("code","placeholder");put("test_code","wait")})
  assertEquals(ToolState.REJECTED,r.getToolByName("error_timeout_tool")?.state)
  assertTrue(r.getToolByName("error_timeout_tool")?.error.orEmpty().contains("30 seconds"))
  r.close()
 }
}