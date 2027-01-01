package com.example.mcpfactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ApplicationProvider
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.mcpfactory.tools.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
@RunWith(AndroidJUnit4::class)
class SmsPermissionTest {
 @Test fun smsWithoutPermissionIsRejected() {
  val c=ApplicationProvider.getApplicationContext<Context>()
  if(ContextCompat.checkSelfPermission(c,Manifest.permission.SEND_SMS)==PackageManager.PERMISSION_GRANTED)return
  val registry=ToolRegistry(c);val tools=AndroidTools(c,registry){_,_->true}
  try { tools.sendSms("+9647700000000","permission test");fail("SMS must be rejected without permission") }
  catch(e:IllegalArgumentException){assertTrue(e.message.orEmpty().contains("permission"))}
  registry.close()
 }
}