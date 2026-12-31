package com.example.mcpfactory.runtime
import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
class PythonRuntime(c:Context){init{if(!Python.isStarted())Python.start(AndroidPlatform(c.applicationContext))}
 fun run(code:String):String{require(code.length<=100000);Python.getInstance().getModule("builtins").callAttr("exec",code);return "Python code completed"}
 suspend fun runAsync(code:String):String=withContext(Dispatchers.IO){run(code)}
}
