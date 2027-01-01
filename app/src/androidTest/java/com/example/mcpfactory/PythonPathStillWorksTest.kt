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
class PythonPathStillWorksTest {
 @Test fun pythonToolStillActivatesAndRuns() {
  val c=ApplicationProvider.getApplicationContext<Context>();val r=ToolRegistry(c);val py=PythonRuntime(c)
  val map=mapOf("python" to py,"javascript" to JavaScriptRuntime(),"shell" to ShellRuntime())
  val f=CreateToolHandler(r,map){_,_->true}
  f.create(buildJsonObject{put("name","python_still_ok");put("description","python");put("code","def run(args): return 5");put("test_code","assert run({}) == 5")})
  assertEquals(ToolState.ACTIVE,r.getToolByName("python_still_ok")?.state)
  assertEquals("5",map.getValue("python").run(r.getToolByName("python_still_ok")!!.code,"{}"));r.close()
 }
}