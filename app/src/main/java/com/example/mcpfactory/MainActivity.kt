package com.example.mcpfactory
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.mcpfactory.mcp.*
import com.example.mcpfactory.tools.ToolRegistry

class MainActivity:ComponentActivity(){
 private lateinit var server:McpServer
 private lateinit var auth:Auth
 private var serverRunning=false
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  val registry=ToolRegistry(this)
  auth=Auth(this)
  server=McpServer(this,registry,auth)
  setContent{MaterialTheme{var running by remember{mutableStateOf(false)}
   Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
    Text("MCP Tool Factory",style=MaterialTheme.typography.headlineMedium)
    Text("127.0.0.1:8765")
    Text("Bearer token: "+auth.token)
    Button(onClick={if(running)stopMcpServer()else startMcpServer();running=serverRunning}){
     Text(if(running)"Stop server"else"Start server")
    }
    Text("Active tools: "+registry.activeTools().size)
   }
  }}
 }
 /** The same entry point is used by the UI and instrumentation smoke test. */
 fun startMcpServer(){server.start();serverRunning=true}
 fun stopMcpServer(){server.stop();serverRunning=false}
 fun bearerToken():String=auth.token
 override fun onDestroy(){if(::server.isInitialized)server.stop();super.onDestroy()}
}
