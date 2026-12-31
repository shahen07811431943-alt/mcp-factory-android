package com.example.mcpfactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.example.mcpfactory.tools.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class AndroidToolsMCPTest {
 @Test fun deviceInfoReturnsJson() {
  val c=ApplicationProvider.getApplicationContext<Context>();val registry=ToolRegistry(c)
  val tools=AndroidTools(c,registry){_,_->true}
  val json=org.json.JSONObject(tools.getDeviceInfo())
  assertTrue(json.has("model"));assertTrue(json.has("sdk_int"));registry.close()
 }
}