package com.example.mcpfactory.tools
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.content.ContentValues
class ToolRegistry(c:Context):SQLiteOpenHelper(c,"mcp_factory.db",null,1){
 override fun onCreate(db:SQLiteDatabase){db.execSQL("CREATE TABLE tools(name TEXT PRIMARY KEY,description TEXT NOT NULL,input_schema TEXT NOT NULL,code TEXT NOT NULL,state TEXT NOT NULL,error TEXT)");db.execSQL("CREATE TABLE audit_log(id INTEGER PRIMARY KEY AUTOINCREMENT,event TEXT,detail TEXT,created_at INTEGER)")}
 override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){}
 @Synchronized fun save(t:ToolRecord){val v=ContentValues().apply{put("name",t.name);put("description",t.description);put("input_schema",t.inputSchema);put("code",t.code);put("state",t.state.name);put("error",t.error)};writableDatabase.insertWithOnConflict("tools",null,v,SQLiteDatabase.CONFLICT_REPLACE);audit("state",t.name+":"+t.state.name)}
 @Synchronized fun activeTools():List<ToolRecord> = readableDatabase.rawQuery("SELECT name,description,input_schema,code,state,error FROM tools WHERE state='ACTIVE'",null).use{c->buildList{while(c.moveToNext())add(ToolRecord(c.getString(0),c.getString(1),c.getString(2),c.getString(3),ToolState.valueOf(c.getString(4)),c.getString(5)))}}
 @Synchronized fun audit(event:String,detail:String){writableDatabase.execSQL("INSERT INTO audit_log(event,detail,created_at) VALUES(?,?,?)",arrayOf(event,detail.take(2000),System.currentTimeMillis()))}
}
