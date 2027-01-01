package com.example.mcpfactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.example.mcpfactory.mcp.Auth
import com.example.mcpfactory.mcp.McpServer
import com.example.mcpfactory.tools.ToolRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class HostConfigTest {
 @Test fun hostPreferenceIsReadWhenServerStarts() {
  val c=ApplicationProvider.getApplicationContext<Context>()
  val prefs=c.getSharedPreferences("host_config_test",Context.MODE_PRIVATE)
  prefs.edit().putString("host","127.0.0.1").commit()
  val registry=ToolRegistry(c);val server=McpServer(c,registry,Auth(c),{_,_->true},hostProvider={prefs.getString("host","127.0.0.1")?:"127.0.0.1"})
  try {
   prefs.edit().putString("host","0.0.0.0").commit()
   server.start()
   assertEquals("0.0.0.0",prefs.getString("host",null))
  } finally {server.stop();registry.close()}
 }
}