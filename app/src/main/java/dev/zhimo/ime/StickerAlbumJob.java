package dev.zhimo.ime;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.provider.MediaStore;
import android.util.SparseArray;

/** Media notifications are hints. A separate periodic job also covers unindexed cache writes. */
public final class StickerAlbumJob extends JobService {
    private static final int MEDIA_CHANGES=33, CACHE_CATCH_UP=34;
    private final SparseArray<JobParameters> active=new SparseArray<>();

    private static boolean cacheWanted(Context c) {
        return StickerCacheWrites.enabled(c) && StickerCacheWrites.hasPermission(c);
    }
    private static boolean wanted(Context c,int id) {
        return cacheWanted(c) || (id==MEDIA_CHANGES && new Prefs(c).autoStickerCapture() && StickerFolder.configured(c));
    }

    static void reconcile(Context c) {
        if(cacheWanted(c)) StickerCacheObserver.observeMedia(c);
        else StickerCacheObserver.clear();
        JobScheduler scheduler=c.getSystemService(JobScheduler.class);
        if(scheduler==null) return;
        for(int id:new int[]{MEDIA_CHANGES,CACHE_CATCH_UP}) {
            boolean scheduled=scheduler.getPendingJob(id)!=null;
            if(wanted(c,id)) {
                if(!scheduled) schedule(c,scheduler,id);
            } else if(scheduled) scheduler.cancel(id);
        }
    }

    private static boolean schedule(Context c,JobScheduler scheduler,int id) {
        JobInfo.Builder job=new JobInfo.Builder(id,new ComponentName(c,StickerAlbumJob.class));
        if(id==CACHE_CATCH_UP) {
            // MediaStore cannot wake a killed process for legacy files outside its index.
            long interval=android.os.Build.VERSION.SDK_INT<=28?15*60_000L:60*60_000L;
            try { return scheduler.schedule(job.setPeriodic(interval).build())==JobScheduler.RESULT_SUCCESS; }
            catch(RuntimeException unavailable) { return false; }
        }
        job.addTriggerContentUri(new JobInfo.TriggerContentUri(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS));
        if(android.os.Build.VERSION.SDK_INT>=29) {
            job.addTriggerContentUri(new JobInfo.TriggerContentUri(
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS));
        }
        try { return scheduler.schedule(job.setTriggerContentUpdateDelay(2000).setTriggerContentMaxDelay(20000).build())
                ==JobScheduler.RESULT_SUCCESS; }
        catch(RuntimeException unavailable) { return false; }
    }

    @Override public boolean onStartJob(JobParameters params) {
        int id=params.getJobId();
        if(!wanted(this,id)) { reconcile(this); return false; }
        if(cacheWanted(this)) StickerCacheObserver.observeMedia(this);
        active.put(id,params);
        Runnable finished=()->{
            if(active.get(id)!=params) return;
            active.remove(id);
            if(id==MEDIA_CHANGES && wanted(this,id)) {
                JobScheduler scheduler=getSystemService(JobScheduler.class);
                // Replacing a triggered job preserves changes that arrived during the scan.
                if(scheduler!=null && schedule(this,scheduler,id)) return;
            }
            jobFinished(params,false);
        };
        if(id==CACHE_CATCH_UP) StickerFolder.refreshCacheForJob(this,finished);
        else StickerFolder.refreshForJob(this,finished);
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        int id=params.getJobId();
        if(active.get(id)!=params) return false;
        active.remove(id); return id==MEDIA_CHANGES && wanted(this,id);
    }

    public static final class Restore extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent intent) { reconcile(c); }
    }
}
