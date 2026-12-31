package com.example.mcpfactory.runtime
import java.io.File
import java.security.MessageDigest
object BinaryRuntime{
 fun sha256(file:File):String=file.inputStream().use{input->val d=MessageDigest.getInstance("SHA-256");val b=ByteArray(8192);while(true){val n=input.read(b);if(n<0)break;d.update(b,0,n)};d.digest().joinToString(""){"%02x".format(it)}}
 fun verify(file:File,expected:String)=MessageDigest.isEqual(sha256(file).lowercase().toByteArray(),expected.lowercase().toByteArray())
}
