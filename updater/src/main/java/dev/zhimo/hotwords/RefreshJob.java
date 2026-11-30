package dev.zhimo.hotwords;

import android.app.job.*;
import android.content.*;

public final class RefreshJob extends JobService {
    static final int ID = 31;
    private Thread running;
    static boolean enabled(Context context) { return context.getSystemService(JobScheduler.class).getPendingJob(ID) != null; }
    static boolean schedule(Context context, boolean on) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (!on) { scheduler.cancel(ID); return true; }
        JobInfo job = new JobInfo.Builder(ID, new ComponentName(context, RefreshJob.class))
                .setPeriodic(6 * 3600000L).setPersisted(true).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build();
        return scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS;
    }
    @Override public boolean onStartJob(JobParameters params) {
        running = new Thread(() -> {
            try {
                byte[] data = PublicFeed.fetch();
                if (!Thread.currentThread().isInterrupted() && enabled(this)) PublicFeed.publish(this, data);
            } catch (Exception ignored) { /* The next scheduled refresh retries. */ }
            if (!Thread.currentThread().isInterrupted()) jobFinished(params, false);
        }, "public-board-download");
        running.start(); return true;
    }
    @Override public boolean onStopJob(JobParameters params) { if (running != null) running.interrupt(); return false; }
}
