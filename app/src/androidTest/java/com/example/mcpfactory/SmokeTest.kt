package com.example.mcpfactory

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.net.HttpURLConnection
import java.net.URL

@RunWith(AndroidJUnit4::class)
class SmokeTest {
 @Test
 fun launchesStartsServerAndHealthReturns200() {
  ActivityScenario.launch(MainActivity::class.java).use { scenario ->
   var token = ""
   scenario.onActivity { activity ->
    token = activity.bearerToken()
    activity.startMcpServer()
   }
   assertFalse("Bearer token must not be empty", token.isBlank())
   Thread.sleep(2000)
   val connection = (URL("http://127.0.0.1:8765/health").openConnection() as HttpURLConnection)
   try {
    connection.requestMethod = "GET"
    connection.connectTimeout = 5000
    connection.readTimeout = 5000
    assertEquals(200, connection.responseCode)
   } finally {
    connection.disconnect()
   }
  }
 }
}
