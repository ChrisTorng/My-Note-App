package tw.idv.christorng.mynoteapp;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.Objects;

/** SQLite is the source of truth while offline. A pending flag survives process termination. */
final class LocalDb extends SQLiteOpenHelper {
    static final class Note {
        String id, categoryId, content, originDeviceId, originDeviceName, updatedDeviceId, updatedDeviceName;
        long createdAt, updatedAt;
        Long archivedAt;
        int revision;
        boolean dirty, archivePending;
        String baseContent, baseCategoryId, chainId, operationId;
        long editAt;

        String op() { return operationId == null ? "legacy-"+id+"-"+revision : operationId; }

        JSONObject json() throws Exception {
            JSONObject value = new JSONObject().put("id", id).put("categoryId", categoryId)
                    .put("content", content).put("createdAt", createdAt).put("updatedAt", updatedAt)
                    .put("revision", revision);
            value.put("archivedAt", archivedAt == null ? JSONObject.NULL : archivedAt);
            value.put("baseContent", baseContent == null ? JSONObject.NULL : baseContent);
            value.put("baseCategoryId", baseCategoryId == null ? JSONObject.NULL : baseCategoryId);
            value.put("chainId", chainId == null ? op() : chainId);
            value.put("operationId", op());
            value.put("editAt", editAt == 0 ? updatedAt : editAt);
            return value;
        }
        static Note remote(JSONObject object) {
            Note n = new Note();
            n.id = object.optString("id");
            n.categoryId = object.optString("categoryId", "inbox");
            n.content = object.optString("content", "");
            n.originDeviceId = object.optString("originDeviceId", "");
            n.originDeviceName = object.optString("originDeviceName", "");
            n.updatedDeviceId = object.isNull("updatedDeviceId") ? null : object.optString("updatedDeviceId",null);
            n.updatedDeviceName = object.isNull("updatedDeviceName") ? null : object.optString("updatedDeviceName",null);
            n.createdAt = object.optLong("createdAt");
            n.updatedAt = object.optLong("updatedAt");
            n.archivedAt = object.isNull("archivedAt") ? null : object.optLong("archivedAt");
            n.revision = object.optInt("revision");
            return n;
        }
    }
    static final class Category {
        String id, name;
        Category(String id, String name) { this.id=id; this.name=name; }
    }

    LocalDb(Context context) { super(context.getApplicationContext(), "mynote-native.db", null, 3); }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE notes (id TEXT PRIMARY KEY, category_id TEXT NOT NULL, content TEXT NOT NULL, origin_device_id TEXT NOT NULL, origin_device_name TEXT NOT NULL, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, archived_at INTEGER, revision INTEGER NOT NULL, dirty INTEGER NOT NULL DEFAULT 0, archive_pending INTEGER NOT NULL DEFAULT 0, base_content TEXT, base_category_id TEXT, chain_id TEXT, operation_id TEXT, edit_at INTEGER NOT NULL DEFAULT 0, updated_device_id TEXT, updated_device_name TEXT)");
        db.execSQL("CREATE INDEX notes_category ON notes(category_id,updated_at DESC)");
        db.execSQL("CREATE TABLE categories (id TEXT PRIMARY KEY, name TEXT NOT NULL, pos INTEGER NOT NULL)");
        db.execSQL("INSERT INTO categories (id,name,pos) VALUES ('inbox','Inbox',0)");
        db.execSQL("CREATE TABLE tombstones (id TEXT PRIMARY KEY, payload TEXT)");
    }
    @Override public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion) {
        if(oldVersion<2){
            db.execSQL("ALTER TABLE notes ADD COLUMN base_content TEXT");
            db.execSQL("ALTER TABLE notes ADD COLUMN base_category_id TEXT");
            db.execSQL("ALTER TABLE notes ADD COLUMN chain_id TEXT");
            db.execSQL("ALTER TABLE notes ADD COLUMN operation_id TEXT");
            db.execSQL("ALTER TABLE notes ADD COLUMN edit_at INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE tombstones ADD COLUMN payload TEXT");
        }
        if(oldVersion<3){
            db.execSQL("ALTER TABLE notes ADD COLUMN updated_device_id TEXT");
            db.execSQL("ALTER TABLE notes ADD COLUMN updated_device_name TEXT");
        }
    }

    private Note map(Cursor c) {
        Note n = new Note();
        n.id=c.getString(0); n.categoryId=c.getString(1); n.content=c.getString(2);
        n.originDeviceId=c.getString(3); n.originDeviceName=c.getString(4);
        n.createdAt=c.getLong(5); n.updatedAt=c.getLong(6);
        n.archivedAt=c.isNull(7)?null:c.getLong(7);
        n.revision=c.getInt(8); n.dirty=c.getInt(9)!=0; n.archivePending=c.getInt(10)!=0;
        n.baseContent=c.getString(11);n.baseCategoryId=c.getString(12);n.chainId=c.getString(13);n.operationId=c.getString(14);n.editAt=c.getLong(15);
        n.updatedDeviceId=c.getString(16);n.updatedDeviceName=c.getString(17);
        return n;
    }
    private static final String FIELDS="id,category_id,content,origin_device_id,origin_device_name,created_at,updated_at,archived_at,revision,dirty,archive_pending,base_content,base_category_id,chain_id,operation_id,edit_at,updated_device_id,updated_device_name";

    synchronized Note find(String id) {
        try (Cursor c=getReadableDatabase().rawQuery("SELECT "+FIELDS+" FROM notes WHERE id=?",new String[]{id})) {
            return c.moveToFirst()?map(c):null;
        }
    }
    synchronized List<Note> list(boolean archived, String category, String query) {
        List<Note> result = new ArrayList<>();
        String normalized = query.trim().toLowerCase(java.util.Locale.ROOT);
        try (Cursor c=getReadableDatabase().rawQuery("SELECT "+FIELDS+" FROM notes WHERE "
                +(archived?"archived_at IS NOT NULL":"archived_at IS NULL")+" ORDER BY updated_at DESC",null)) {
            while(c.moveToNext()) {
                Note n=map(c);
                if(!normalized.isEmpty()) {
                    SimpleDateFormat date = new SimpleDateFormat("yyyy/MM/dd (E) HH:mm", Locale.TAIWAN);
                    String searchable=n.content+" "+n.originDeviceName+" "+(n.updatedDeviceName==null?"":n.updatedDeviceName)+" "+n.categoryId
                            +" "+date.format(new Date(n.createdAt))
                            +" "+date.format(new Date(n.updatedAt));
                    if(!searchable.toLowerCase(Locale.ROOT).contains(normalized)) continue;
                } else if (!"all".equals(category) && !n.categoryId.equals(category)) continue;
                result.add(n);
            }
        }
        return result;
    }
    synchronized int currentCount(String category) {
        try(Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM notes WHERE category_id=? AND archived_at IS NULL",new String[]{category})){return c.moveToFirst()?c.getInt(0):0;}
    }
    synchronized int[] counts(String category,String query) {
        if(!query.trim().isEmpty())return new int[]{list(false,category,query).size(),list(true,category,query).size()};
        try(Cursor c=getReadableDatabase().rawQuery("SELECT SUM(CASE WHEN archived_at IS NULL THEN 1 ELSE 0 END),SUM(CASE WHEN archived_at IS NOT NULL THEN 1 ELSE 0 END) FROM notes WHERE category_id=?",new String[]{category})){return c.moveToFirst()?new int[]{c.getInt(0),c.getInt(1)}:new int[]{0,0};}
    }
    synchronized List<Note> dirtyNotes() {
        List<Note> notes=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT "+FIELDS+" FROM notes WHERE dirty=1 ORDER BY updated_at",null)) {
            while(c.moveToNext()) notes.add(map(c));
        }
        return notes;
    }
    synchronized List<Note> pendingArchives() {
        List<Note> notes=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT "+FIELDS+" FROM notes WHERE archive_pending=1",null)) {
            while(c.moveToNext()) notes.add(map(c));
        }
        return notes;
    }
    synchronized List<JSONObject> pendingDeletes() throws Exception {
        List<JSONObject> items=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,payload FROM tombstones",null)) {
            while(c.moveToNext()){
                String id=c.getString(0);
                items.add(c.isNull(1)?new JSONObject().put("id",id).put("operationId","legacy-delete-"+id).put("revision",1):new JSONObject(c.getString(1)));
            }
        }
        return items;
    }

    private ContentValues values(Note n) {
        ContentValues v = new ContentValues();
        v.put("id",n.id);v.put("category_id",n.categoryId);v.put("content",n.content);
        v.put("origin_device_id",n.originDeviceId);v.put("origin_device_name",n.originDeviceName);
        v.put("created_at",n.createdAt);v.put("updated_at",n.updatedAt);
        if(n.archivedAt==null)v.putNull("archived_at");else v.put("archived_at",n.archivedAt);
        v.put("revision",n.revision);v.put("dirty",n.dirty?1:0);v.put("archive_pending",n.archivePending?1:0);
        v.put("base_content",n.baseContent);v.put("base_category_id",n.baseCategoryId);v.put("chain_id",n.chainId);v.put("operation_id",n.operationId);v.put("edit_at",n.editAt);
        v.put("updated_device_id",n.updatedDeviceId);v.put("updated_device_name",n.updatedDeviceName);
        return v;
    }
    synchronized void saveEdit(Note n,String content,String category,long updatedAt) {
        Note current=find(n.id);
        // The editor may still show the submitted text after a merged acknowledgement.
        // Use what was actually visible as the common ancestor, not unseen server text.
        if(current!=null&&current.dirty&&Objects.equals(current.op(),n.op())){
            n.baseContent=current.baseContent;
            n.baseCategoryId=current.baseCategoryId;
            n.chainId=current.chainId==null?current.op():current.chainId;
        }else{
            n.baseContent=n.revision==0?null:n.content;
            n.baseCategoryId=n.revision==0?null:n.categoryId;
            n.chainId=UUID.randomUUID().toString();
        }
        n.operationId=UUID.randomUUID().toString();
        n.editAt=System.currentTimeMillis();
        n.revision=Math.max(n.revision,current==null?0:current.revision)+1;
        n.content=content;n.categoryId=category;n.updatedAt=updatedAt;n.dirty=true;
        if(current!=null){
            n.archivedAt=current.archivedAt;n.archivePending=current.archivePending;
            n.originDeviceName=current.originDeviceName;
        }
        getWritableDatabase().insertWithOnConflict("notes",null,values(n),SQLiteDatabase.CONFLICT_REPLACE);
    }
    synchronized void archive(String id,boolean archived) {
        ContentValues v=new ContentValues();
        if(archived)v.put("archived_at",System.currentTimeMillis());else v.putNull("archived_at");
        v.put("archive_pending",1);
        getWritableDatabase().update("notes",v,"id=?",new String[]{id});
    }
    synchronized void remove(Note viewed) {
        String id=viewed.id;
        Note current=find(id);
        String base=viewed.revision==0?null:viewed.content,category=viewed.revision==0?null:viewed.categoryId;
        String chain=UUID.randomUUID().toString();
        int sequence=Math.max(viewed.revision,current==null?0:current.revision)+1;
        if(current!=null&&current.dirty){
            base=current.baseContent;category=current.baseCategoryId;
            chain=current.chainId==null?current.op():current.chainId;
        }
        JSONObject payload;
        try{
            payload=new JSONObject().put("id",id).put("operationId",UUID.randomUUID().toString())
                .put("chainId",chain).put("revision",sequence).put("editAt",System.currentTimeMillis())
                .put("baseContent",base==null?JSONObject.NULL:base)
                .put("baseCategoryId",category==null?JSONObject.NULL:category);
        }catch(Exception e){throw new IllegalStateException(e);}
        SQLiteDatabase d=getWritableDatabase();
        d.beginTransaction();
        try {
            d.delete("notes","id=?",new String[]{id});
            ContentValues v=new ContentValues();v.put("id",id);v.put("payload",payload.toString());
            d.insertWithOnConflict("tombstones",null,v,SQLiteDatabase.CONFLICT_IGNORE);
            d.setTransactionSuccessful();
        } finally { d.endTransaction(); }
    }
    synchronized void acknowledge(Note sent,JSONObject response) throws Exception {
        if(!response.has("note"))throw new IllegalStateException("Invalid sync response");
        Note current=find(sent.id);
        if(current==null||!current.dirty||!current.op().equals(sent.op()))return;
        SQLiteDatabase d=getWritableDatabase();
        if(response.isNull("note")){
            d.delete("notes","id=?",new String[]{sent.id});
        }else{
            Note remote=Note.remote(response.getJSONObject("note"));
            if(current.archivePending){
                remote.archivedAt=current.archivedAt;remote.archivePending=true;
            }
            d.insertWithOnConflict("notes",null,values(remote),SQLiteDatabase.CONFLICT_REPLACE);
        }
    }
    synchronized void clearArchive(String id,boolean archived) {
        getWritableDatabase().execSQL("UPDATE notes SET archive_pending=0 WHERE id=? AND (archived_at IS NOT NULL)=?",new Object[]{id,archived?1:0});
    }
    synchronized void clearDelete(String id) { getWritableDatabase().delete("tombstones","id=?",new String[]{id}); }

    synchronized List<Category> categories() {
        List<Category> result=new ArrayList<>();
        try(Cursor c=getReadableDatabase().rawQuery("SELECT id,name FROM categories ORDER BY pos",null)) {
            while(c.moveToNext()) result.add(new Category(c.getString(0),c.getString(1)));
        }
        return result;
    }

    synchronized void merge(JSONObject state) {
        SQLiteDatabase d=getWritableDatabase();
        d.beginTransaction();
        try {
            JSONArray serverNotes=state.optJSONArray("notes");
            JSONArray serverCategories=state.optJSONArray("categories");
            Set<String> remoteIds=new HashSet<>(), deleted=new HashSet<>(), tombstones=new HashSet<>();
            JSONArray deletedIds=state.optJSONArray("deletedIds");
            if(deletedIds!=null)for(int i=0;i<deletedIds.length();i++)deleted.add(deletedIds.optString(i));
            try(Cursor c=d.rawQuery("SELECT id FROM tombstones",null)) {while(c.moveToNext())tombstones.add(c.getString(0));}
            if(serverNotes!=null)for(int i=0;i<serverNotes.length();i++) {
                JSONObject source=serverNotes.optJSONObject(i);
                if(source==null)continue;
                Note remote=Note.remote(source);
                if(remote.id.isEmpty())continue;
                remoteIds.add(remote.id);
                if(tombstones.contains(remote.id))continue;
                Note local=null;
                try(Cursor c=d.rawQuery("SELECT "+FIELDS+" FROM notes WHERE id=?",new String[]{remote.id})) {
                    if(c.moveToFirst()) local=map(c);
                }
                if(local!=null) {
                    if(local.dirty) {
                        if(!local.archivePending)local.archivedAt=remote.archivedAt;
                        d.insertWithOnConflict("notes",null,values(local),SQLiteDatabase.CONFLICT_REPLACE);
                        continue;
                    }
                    if(local.archivePending) {
                        remote.archivedAt=local.archivedAt;
                        remote.archivePending=true;
                    }
                }
                d.insertWithOnConflict("notes",null,values(remote),SQLiteDatabase.CONFLICT_REPLACE);
            }
            // A missing remote note is deleted unless there is a local edit or archive not yet uploaded.
            List<String> removeIds=new ArrayList<>();
            try(Cursor c=d.rawQuery("SELECT id,dirty,archive_pending FROM notes",null)) {
                while(c.moveToNext()) {
                    String id=c.getString(0);
                    if((!remoteIds.contains(id) && c.getInt(1)==0 && c.getInt(2)==0)
                            || (deleted.contains(id) && c.getInt(1)==0))removeIds.add(id);
                }
            }
            for(String id:removeIds)d.delete("notes","id=?",new String[]{id});
            if(serverCategories!=null) {
                d.delete("categories",null,null);
                for(int i=0;i<serverCategories.length();i++) {
                    JSONObject c=serverCategories.optJSONObject(i);
                    if(c==null)continue;
                    ContentValues values=new ContentValues();
                    values.put("id",c.optString("id"));values.put("name",c.optString("name"));values.put("pos",i);
                    d.insertWithOnConflict("categories",null,values,SQLiteDatabase.CONFLICT_REPLACE);
                }
            }
            d.setTransactionSuccessful();
        }finally{d.endTransaction();}
    }
}
