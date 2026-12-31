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
class UnknownLanguageTest {
 @Test fun unknownLanguageIsRejectedWithReason() {
  val c=ApplicationProvider.getApplicationContext<Context>();val r=ToolRegistry(c)
  val f=CreateToolHandler(r,mapOf("python" to PythonRuntime(c),"javascript" to JavaScriptRuntime(),"shell" to ShellRuntime())){_,_->true}
  val out=f.create(buildJsonObject{put("name","unknown_lang_tool");put("description","invalid");put("language","unknown");put("code","x");put("test_code","")})
  assertTrue(out.contains("unsupported language"));assertEquals(ToolState.REJECTED,r.getToolByName("unknown_lang_tool")?.state)
  r.close()
 }
}