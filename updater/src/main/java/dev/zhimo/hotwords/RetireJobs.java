package dev.zhimo.hotwords;

import android.app.job.JobScheduler;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** The old updater UID can only cancel its own scheduled jobs. */
public final class RetireJobs extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            context.getSystemService(JobScheduler.class).cancelAll();
        }
    }
}
