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

/** A media notification is only a wake-up signal. The scanner reads the user's SAF trees. */
public final class StickerAlbumJob extends JobService {
    private static final int ID=33;
    private JobParameters active;

    private static boolean wanted(Context c) {
        return new Prefs(c).autoStickerCapture() && StickerFolder.configured(c);
    }

    static void reconcile(Context c) {
        JobScheduler scheduler=c.getSystemService(JobScheduler.class);
        if(scheduler==null) return;
        if(wanted(c)) {
            if(scheduler.getPendingJob(ID)==null) schedule(c,scheduler);
        } else if(scheduler.getPendingJob(ID)!=null) scheduler.cancel(ID);
    }

    private static boolean schedule(Context c,JobScheduler scheduler) {
        JobInfo.Builder job=new JobInfo.Builder(ID,new ComponentName(c,StickerAlbumJob.class));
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
        if(!wanted(this)) return false;
        active=params;
        StickerFolder.refreshForJob(this,()->{
            if(active!=params) return;
            active=null;
            JobScheduler scheduler=getSystemService(JobScheduler.class);
            // Replacing this job after its scan carries forward notifications received during the scan.
            if(!wanted(this) || scheduler==null || !schedule(this,scheduler)) jobFinished(params,false);
        });
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        if(active!=params) return false;
        active=null; return wanted(this);
    }

    public static final class Restore extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent intent) { reconcile(c); }
    }
}
