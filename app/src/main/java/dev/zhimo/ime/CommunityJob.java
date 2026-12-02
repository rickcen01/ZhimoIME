package dev.zhimo.ime;

import android.app.job.*;
import android.content.ComponentName;
import android.content.Context;

public final class CommunityJob extends JobService {
    private static final int ID = 0x5a43;
    private Thread running;
    private JobParameters activeJob;
    static boolean enabled(Context context) {
        return context.getSystemService(JobScheduler.class).getPendingJob(ID) != null;
    }
    static boolean schedule(Context context, boolean on) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (!on) { scheduler.cancel(ID); return true; }
        JobInfo job = new JobInfo.Builder(ID, new ComponentName(context, CommunityJob.class))
                .setPeriodic(7L * 24 * 3600000).setPersisted(true)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build();
        return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS;
    }
    @Override public boolean onStartJob(JobParameters params) {
        activeJob = params;
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        running = new Thread(() -> {
            try { CommunityWords.get(this).update(); }
            catch (Exception unavailable) { /* Keep the last validated snapshot. */ }
            if (!Thread.currentThread().isInterrupted()) LargeWords.get(this).updateInstalled();
            main.post(() -> {
                if (activeJob == params) { activeJob = null; jobFinished(params, false); }
            });
        }, "community-dictionary-update");
        running.start(); return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        activeJob = null;
        LargeWords.get(this).cancelJob(running);
        if (running != null) running.interrupt();
        return false;
    }
}
