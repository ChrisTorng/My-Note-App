package tw.idv.christorng.mynoteapp;

import org.json.JSONObject;

/** Foreground sync only: no persistent service, receiver, polling daemon, or wake lock. */
final class SyncEngine {
    private final ApiClient api;
    private final LocalDb db;
    SyncEngine(ApiClient api, LocalDb db) { this.api=api; this.db=db; }

    void run() throws Exception {
        for (LocalDb.Note note:db.dirtyNotes()) {
            if (note.content.trim().isEmpty()) continue;
            JSONObject accepted=api.request("/note-v2", "PUT", note.json());
            db.acknowledge(note,accepted);
        }
        for (LocalDb.Note note:db.pendingArchives()) {
            JSONObject req=new JSONObject().put("id",note.id).put("archived",note.archivedAt!=null);
            try { api.request("/archive", "PATCH", req); }
            catch(ApiClient.ApiException e){if(e.code!=404)throw e;}
            db.clearArchive(note.id,note.archivedAt!=null);
        }
        for (JSONObject deletion:db.pendingDeletes()) {
            api.request("/note-v2", "DELETE", deletion);
            db.clearDelete(deletion.getString("id"));
        }
        JSONObject remote=api.request("/state?version="+api.remoteVersion(),"GET",null);
        if (!remote.optBoolean("unchanged",false)) {
            db.merge(remote);
            api.setRemoteVersion(remote.optInt("version",0));
        }
    }
}
