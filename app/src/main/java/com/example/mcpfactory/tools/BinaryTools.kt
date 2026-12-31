package com.example.mcpfactory.tools

import org.apache.commons.compress.archivers.ar.ArArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class PackageMetadata(val packageName:String,val filename:String,val sha256:String,val depends:List<String>,val size:Long)
interface BinaryInstaller {
 fun fetchPackageMetadata(packageName:String):String
 fun parseMetadata(raw:String):PackageMetadata
 fun downloadDeb(url:String,targetFile:File)
 fun verifySha256(file:File,expectedSha256:String):Boolean
 fun extractDeb(archive:File,destination:File):List<File>
 fun testViaLinker64(executable:File,arguments:List<String>,libraryDirectory:File):String
}
class TermuxBinaryInstaller:BinaryInstaller {
 companion object { const val METADATA_URL="https://packages.termux.dev/apt/termux-main/dists/stable/main/binary-aarch64/Packages";private const val MAX_DEB=50L*1024*1024 }
 override fun fetchPackageMetadata(packageName:String):String {
  require(packageName.matches(Regex("[a-z0-9][a-z0-9+.-]{0,127}")))
  val c=URL(METADATA_URL).openConnection() as HttpURLConnection
  c.connectTimeout=15000;c.readTimeout=15000;c.requestMethod="GET";c.setRequestProperty("User-Agent","mcp-factory-android/1.0")
  try {
   check(c.responseCode==200){"Termux metadata HTTP ${c.responseCode}"}
   val all=c.inputStream.bufferedReader(Charsets.UTF_8).use{it.readText()}
   require(all.length<=32*1024*1024){"Metadata exceeds size limit"}
   return all.split(Regex("\\r?\\n\\r?\\n")).firstOrNull{block->block.lineSequence().any{it.trim()=="Package: $packageName"}}?:error("Package not found: $packageName")
  } finally {c.disconnect()}
 }
 override fun parseMetadata(raw:String):PackageMetadata {
  val fields=raw.lineSequence().mapNotNull{line->val i=line.indexOf(':');if(i<=0)null else line.substring(0,i).trim() to line.substring(i+1).trim()}.toMap()
  val name=fields["Package"]?:error("Metadata missing Package")
  val filename=fields["Filename"]?:error("Metadata missing Filename")
  require(!filename.startsWith("/")&&!filename.split('/').contains("..")){"Unsafe package filename"}
  val hash=fields["SHA256"]?:error("Metadata missing SHA256")
  require(hash.matches(Regex("[A-Fa-f0-9]{64}"))){"Invalid SHA256"}
  val depends=fields["Depends"].orEmpty().split(',').map{it.trim().substringBefore(' ').substringBefore('(')}.filter{it.matches(Regex("[a-z0-9][a-z0-9+.-]{0,127}"))}
  return PackageMetadata(name,filename,hash,depends,fields["Size"]?.toLongOrNull()?:0L)
 }
 override fun downloadDeb(url:String,targetFile:File) {
  val c=URL(url).openConnection() as HttpURLConnection;c.connectTimeout=15000;c.readTimeout=30000;c.instanceFollowRedirects=true
  try {
   check(c.responseCode==200){"Package download HTTP ${c.responseCode}"}
   val length=c.contentLengthLong;require(length in 1..MAX_DEB){"Package exceeds 50MB limit"}
   targetFile.parentFile?.mkdirs()
   c.inputStream.use{input->FileOutputStream(targetFile).use{out->val b=ByteArray(8192);var total=0L;while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=MAX_DEB){"Package exceeds 50MB limit"};out.write(b,0,n)}}}
  } finally {c.disconnect()}
 }
 override fun verifySha256(file:File,expectedSha256:String):Boolean {
  require(expectedSha256.matches(Regex("[A-Fa-f0-9]{64}"))){"Expected SHA-256 must contain 64 hexadecimal characters"}
  if(!file.isFile)return false
  val digest=MessageDigest.getInstance("SHA-256")
  file.inputStream().buffered().use{input->val b=ByteArray(8192);while(true){val n=input.read(b);if(n<0)break;digest.update(b,0,n)}}
  val actual=digest.digest().joinToString(""){"%02x".format(it)}
  return MessageDigest.isEqual(actual.toByteArray(),expectedSha256.lowercase().toByteArray())
 }
 override fun extractDeb(archive:File,destination:File):List<File> {
  require(archive.isFile&&archive.length()<=MAX_DEB){"Invalid or oversized deb"}
  val extracted=mutableListOf<File>();destination.mkdirs()
  ArArchiveInputStream(archive.inputStream().buffered()).use{ar->
   var entry=ar.nextArEntry
   while(entry!=null){
    if(entry.name.startsWith("data.tar")) {
     val payload=File.createTempFile("mcp-data-",".tar",destination)
     try {
      FileOutputStream(payload).use{ar.copyTo(it)}
      val source=payload.inputStream().buffered()
      val tar=if(entry.name.endsWith(".xz"))TarArchiveInputStream(XZCompressorInputStream(source)) else TarArchiveInputStream(source)
      tar.use{t->var item=t.nextTarEntry;var total=0L
       while(item!=null){
        val path=item.name.removePrefix("./")
        val allowed=path.startsWith("usr/bin/")||path.startsWith("usr/lib/")||path.startsWith("lib/")
        if(allowed&&item.isFile&&(path.startsWith("usr/bin/")||path.substringAfterLast('/').contains(".so"))){
         val out=File(destination,path.substringAfterLast('/')).canonicalFile
         require(out.parentFile==destination.canonicalFile){"Unsafe archive path"}
         out.parentFile?.mkdirs();FileOutputStream(out).use{output->var remaining=item.size;val buffer=ByteArray(8192);while(remaining>0){val count=t.read(buffer,0,minOf(buffer.size.toLong(),remaining).toInt());check(count>0){"Truncated tar entry"};output.write(buffer,0,count);remaining-=count}}
         out.setExecutable(path.startsWith("usr/bin/"),false);extracted.add(out)
        }
        total+=item.size;require(total<=100L*1024*1024){"Extracted payload too large"}
        item=t.nextTarEntry
       }
      }
     } finally {payload.delete()}
    }
    entry=ar.nextArEntry
   }
  }
  return extracted
 }
 override fun testViaLinker64(executable:File,arguments:List<String>,libraryDirectory:File):String {
  require(executable.isFile&&executable.canonicalPath.startsWith(libraryDirectory.parentFile?.canonicalPath?:libraryDirectory.canonicalPath))
  val outputFile=File.createTempFile("mcp-binary-output-",".txt",libraryDirectory)
  try {
   val process=ProcessBuilder(listOf("/system/bin/linker64",executable.absolutePath)+arguments).redirectErrorStream(true).redirectOutput(outputFile).apply{environment()["LD_LIBRARY_PATH"]=libraryDirectory.absolutePath}.start()
   check(process.waitFor(10,TimeUnit.SECONDS)){"Binary execution timed out"}
   val output=outputFile.readText(Charsets.UTF_8).take(65536)
   check(process.exitValue()==0){"Binary failed: $output"}
   return output
  } finally {outputFile.delete()}
 }
}
