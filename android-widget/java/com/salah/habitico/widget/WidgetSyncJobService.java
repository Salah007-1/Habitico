package com.salah.habitico.widget;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

public class WidgetSyncJobService extends JobService {

    private static final int JOB_ID = 7742;

    public static void scheduleRetry(Context ctx) {
        try {
            Context appCtx = ctx.getApplicationContext();
            JobScheduler js = (JobScheduler) appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            ComponentName cn = new ComponentName(appCtx, WidgetSyncJobService.class);
            JobInfo info = new JobInfo.Builder(JOB_ID, cn)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setBackoffCriteria(15_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                    .build();
            js.schedule(info);
        } catch (Exception ignored) {}
    }

    public static void cancelRetry(Context ctx) {
        try {
            JobScheduler js = (JobScheduler) ctx.getApplicationContext().getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js != null) js.cancel(JOB_ID);
        } catch (Exception ignored) {}
    }

    @Override
    public boolean onStartJob(final JobParameters params) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                try {
                    ok = HabiticoWidgetCloudSync.syncNowBlocking(getApplicationContext(), true);
                } catch (Exception ignored) {
                } finally {
                    boolean needsReschedule = !ok && HabiticoWidgetStore.hasPendingCloudActions(getApplicationContext());
                    jobFinished(params, needsReschedule);
                }
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return HabiticoWidgetStore.hasPendingCloudActions(getApplicationContext());
    }
}
