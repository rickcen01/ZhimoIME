package dev.zhimo.hotwords;

import android.app.job.*;
import android.content.*;

public final class SoftwareCheckJob extends JobService {
    private static final int ID = 32;
    private Thread worker;
    static boolean enabled(Context context) {
        return context.getSystemService(JobScheduler.class).getPendingJob(ID) != null;
    }
    static boolean schedule(Context context, boolean on) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (!on) { scheduler.cancel(ID); return true; }
        return scheduler.schedule(new JobInfo.Builder(ID, new ComponentName(context, SoftwareCheckJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                .setPeriodic(24 * 3600000L).build()) == JobScheduler.RESULT_SUCCESS;
    }
    @Override public boolean onStartJob(JobParameters params) {
        worker = new Thread(() -> {
            try { SoftwareRelease.check(this); } catch (Exception ignored) { /* Retry at the next scheduled check. */ }
            if (!Thread.currentThread().isInterrupted()) jobFinished(params, false);
        }, "zhimo-release-check");
        worker.start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params) {
        if (worker != null) worker.interrupt();
        return false;
    }
}
