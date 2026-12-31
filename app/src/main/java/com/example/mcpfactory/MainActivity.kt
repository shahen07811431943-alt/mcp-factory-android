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
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);val registry=ToolRegistry(this);val auth=Auth(this);server=McpServer(this,registry,auth)
 setContent{MaterialTheme{var running by remember{mutableStateOf(false)};Column(Modifier.fillMaxSize().padding(24.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){Text("MCP Tool Factory",style=MaterialTheme.typography.headlineMedium);Text("127.0.0.1:8765");Text("Bearer token: "+auth.token);Button(onClick={if(running)server.stop()else server.start();running=!running}){Text(if(running)"Stop server"else"Start server")};Text("Active tools: "+registry.activeTools().size)}}}}
 override fun onDestroy(){if(::server.isInitialized)server.stop();super.onDestroy()}
}
