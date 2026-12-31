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
class LanguageMatrixTest {
 @Test fun supportedRuntimeMatrix() {
  val c=ApplicationProvider.getApplicationContext<Context>();val r=ToolRegistry(c)
  val map=mapOf("python" to PythonRuntime(c),"javascript" to JavaScriptRuntime(),"shell" to ShellRuntime())
  val f=CreateToolHandler(r,map){_,_->true}
  val samples=listOf(
   Triple("matrix_python","python","def run(args): return 42" to "assert run({}) == 42"),
   Triple("matrix_js","javascript","function run(args){return 42;}" to "if(run({})!==42) throw new Error('expected 42');"),
   Triple("matrix_shell","shell","echo matrix-ok" to "echo shell-test")
  )
  samples.forEach{(name,lang,pair)->
   f.create(buildJsonObject{put("name",name);put("description","matrix");put("language",lang);put("code",pair.first);put("test_code",pair.second)})
   val record=r.getToolByName(name)
   assertEquals("Runtime failed: $lang; inspect stored error: "+record?.error,ToolState.ACTIVE,record?.state)
  }
  r.close()
 }
}