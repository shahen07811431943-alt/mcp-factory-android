package com.example.mcpfactory.tools

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class AuditEntry(val id:Long,val event:String,val detail:String,val createdAt:Long)
class ToolRegistry(context:Context):SQLiteOpenHelper(context,"mcp_factory.db",null,2) {
 override fun onCreate(db:SQLiteDatabase) {
  db.execSQL("CREATE TABLE tools(name TEXT PRIMARY KEY,description TEXT NOT NULL,input_schema TEXT NOT NULL,code TEXT NOT NULL,state TEXT NOT NULL,error TEXT,language TEXT NOT NULL DEFAULT 'python',executable_path TEXT)")
  db.execSQL("CREATE TABLE audit_log(id INTEGER PRIMARY KEY AUTOINCREMENT,event TEXT,detail TEXT,created_at INTEGER)")
 }
 override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) {
  if(oldVersion<2){db.execSQL("ALTER TABLE tools ADD COLUMN language TEXT NOT NULL DEFAULT 'python'");db.execSQL("ALTER TABLE tools ADD COLUMN executable_path TEXT")}
 }
 @Synchronized fun save(t:ToolRecord) {
  val v=ContentValues().apply{put("name",t.name);put("description",t.description);put("input_schema",t.inputSchema);put("code",t.code);put("state",t.state.name);put("error",t.error);put("language",t.language);put("executable_path",t.executablePath)}
  writableDatabase.insertWithOnConflict("tools",null,v,SQLiteDatabase.CONFLICT_REPLACE);audit("state",t.name+":"+t.state.name)
 }
 @Synchronized fun activeTools()=queryTools("SELECT name,description,input_schema,code,state,error,language,executable_path FROM tools WHERE state='ACTIVE'")
 @Synchronized fun allTools()=queryTools("SELECT name,description,input_schema,code,state,error,language,executable_path FROM tools ORDER BY name")
 @Synchronized fun findTool(name:String):ToolRecord?=queryTools("SELECT name,description,input_schema,code,state,error,language,executable_path FROM tools WHERE name=?",arrayOf(name)).firstOrNull()
 fun getToolByName(name:String)=findTool(name)
 @Synchronized fun disableTool(name:String):Boolean{val t=findTool(name)?:return false;save(t.copy(state=ToolState.DISABLED,error="Disabled by user"));audit("disable","name=$name");return true}
 @Synchronized fun deleteTool(name:String):Boolean{val ok=writableDatabase.delete("tools","name=?",arrayOf(name))>0;if(ok)audit("delete","name=$name");return ok}
 @Synchronized fun recentAudit(limit:Int=100):List<AuditEntry> = readableDatabase.rawQuery("SELECT id,event,detail,created_at FROM audit_log ORDER BY id DESC LIMIT ?",arrayOf(limit.coerceIn(1,100).toString())).use{c->buildList{while(c.moveToNext())add(AuditEntry(c.getLong(0),c.getString(1)?: "",c.getString(2)?: "",c.getLong(3)))}}
 @Synchronized fun audit(event:String,detail:String){writableDatabase.execSQL("INSERT INTO audit_log(event,detail,created_at) VALUES(?,?,?)",arrayOf(event,detail.take(2000),System.currentTimeMillis()))}
 private fun queryTools(sql:String,args:Array<String>?=null):List<ToolRecord> = readableDatabase.rawQuery(sql,args).use{c->buildList{while(c.moveToNext())add(ToolRecord(c.getString(0),c.getString(1),c.getString(2),c.getString(3),ToolState.valueOf(c.getString(4)),c.getString(5),if(c.isNull(6))"python" else c.getString(6),if(c.isNull(7))null else c.getString(7)))}}
}
