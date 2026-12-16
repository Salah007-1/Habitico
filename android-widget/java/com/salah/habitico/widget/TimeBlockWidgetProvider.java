package com.salah.habitico.widget;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.view.View;
import android.widget.RemoteViews;

import com.salah.habitico.MainActivity;
import com.salah.habitico.R;

public class TimeBlockWidgetProvider extends AppWidgetProvider {

    public static final String ACTION_TOGGLE_TASK = "com.salah.habitico.widget.ACTION_TOGGLE_TASK";
    public static final String ACTION_REFRESH = "com.salah.habitico.widget.ACTION_REFRESH";
    public static final String ACTION_BLOCK_TICK = "com.salah.habitico.widget.ACTION_BLOCK_TICK";

    public static final String EXTRA_DATE_STR = "extra_date_str";
    public static final String EXTRA_BLOCK_ID = "extra_block_id";
    public static final String EXTRA_TASK_ID = "extra_task_id";
    public static final String EXTRA_IS_FIXED_QUOTA = "extra_is_fixed_quota";
    public static final String EXTRA_RULE_ID = "extra_rule_id";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        for (int appWidgetId : appWidgetIds) {
            updateSingleWidget(context, appWidgetManager, appWidgetId);
        }
        scheduleNextTick(context);
    }

    @Override
    public void onEnabled(Context context) {
        super.onEnabled(context);
        scheduleNextTick(context);
    }

    @Override
    public void onDisabled(Context context) {
        super.onDisabled(context);
        cancelScheduledTick(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();

        if (ACTION_TOGGLE_TASK.equals(action)) {
            String dateStr = intent.getStringExtra(EXTRA_DATE_STR);
            String blockId = intent.getStringExtra(EXTRA_BLOCK_ID);
            String taskId = intent.getStringExtra(EXTRA_TASK_ID);
            boolean isFq = intent.getBooleanExtra(EXTRA_IS_FIXED_QUOTA, false);
            String ruleId = intent.getStringExtra(EXTRA_RULE_ID);
            boolean toggled = HabiticoWidgetStore.toggleTaskLocallyAndQueue(context, dateStr, blockId, taskId, isFq, ruleId);
            updateAllWidgets(context);
            if (toggled) {
                PendingResult pr = goAsync();
                HabiticoWidgetCloudSync.syncAsync(context, true, pr);
            }
        } else if (ACTION_REFRESH.equals(action)) {
            updateAllWidgets(context);
            scheduleNextTick(context);
            PendingResult pr = goAsync();
            HabiticoWidgetCloudSync.syncAsync(context, false, pr);
        } else if (ACTION_BLOCK_TICK.equals(action)
                || Intent.ACTION_BOOT_COMPLETED.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                || Intent.ACTION_DATE_CHANGED.equals(action)) {
            updateAllWidgets(context);
            scheduleNextTick(context);
            if (HabiticoWidgetStore.hasPendingCloudActions(context)) {
                WidgetSyncJobService.scheduleRetry(context);
            }
        }
    }

    public static void updateAllWidgets(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        ComponentName cn = new ComponentName(context, TimeBlockWidgetProvider.class);
        int[] ids = mgr.getAppWidgetIds(cn);
        if (ids == null || ids.length == 0) return;
        mgr.notifyAppWidgetViewDataChanged(ids, R.id.widgetTaskList);
        for (int id : ids) {
            updateSingleWidget(context, mgr, id);
        }
    }

    private static void updateSingleWidget(Context context, AppWidgetManager mgr, int appWidgetId) {
        RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_habitico_timeblock);

        HabiticoWidgetStore.ResolvedBlock resolved = HabiticoWidgetStore.resolveCurrentBlock(context);

        if (resolved == null || resolved.block == null) {
            rv.setTextViewText(R.id.widgetBlockTitle, "⏱️ بلوك الوقت الحالي");
            rv.setTextViewText(R.id.widgetTimeRange, "افتح Habitico للمزامنة");
            rv.setTextViewText(R.id.widgetRemainingPill, "جاهز");
            rv.setTextViewText(R.id.widgetProgressText, "0/0");
            rv.setProgressBar(R.id.widgetProgressBar, 100, 0, false);
            rv.setViewVisibility(R.id.widgetEmptyState, View.VISIBLE);
            rv.setTextViewText(R.id.widgetEmptyState, "افتح تطبيق Habitico مرة واحدة لمزامنة بلوكات اليوم ومهامك هنا ✨");
        } else {
            String icon = resolved.block.optString("icon", "⏱️");
            String name = resolved.block.optString("name", "البلوك الحالي");
            String startStr = HabiticoWidgetStore.formatTime12Ar(resolved.block.optString("startTime", ""));
            String endStr = HabiticoWidgetStore.formatTime12Ar(resolved.block.optString("endTime", ""));
            String rangeStr = (!startStr.isEmpty() && !endStr.isEmpty()) ? (startStr + " – " + endStr) : "";
            String remStr = HabiticoWidgetStore.formatRemainingAr(resolved.remainingMinutes, resolved.isLive, resolved.isTomorrow);

            rv.setTextViewText(R.id.widgetBlockTitle, icon + " " + name);
            rv.setTextViewText(R.id.widgetTimeRange, rangeStr);
            rv.setTextViewText(R.id.widgetRemainingPill, "⏳ " + remStr);

            int pct = resolved.totalCount > 0 ? Math.round((resolved.doneCount * 100f) / resolved.totalCount) : 0;
            rv.setProgressBar(R.id.widgetProgressBar, 100, pct, false);
            rv.setTextViewText(R.id.widgetProgressText, resolved.doneCount + "/" + resolved.totalCount);

            if (resolved.totalCount == 0) {
                rv.setViewVisibility(R.id.widgetEmptyState, View.VISIBLE);
                rv.setTextViewText(R.id.widgetEmptyState, resolved.isTomorrow
                        ? "لا توجد مهام مضافة لأول بلوك غداً بعد — اضغط لفتح التايم بلوكنج"
                        : "لا توجد مهام مضافة في هذا البلوك بعد — اضغط لفتح التايم بلوكنج");
            } else {
                rv.setViewVisibility(R.id.widgetEmptyState, View.GONE);
            }
        }

        // Bind scrollable ListView via RemoteViewsService
        Intent svcIntent = new Intent(context, TimeBlockWidgetService.class);
        svcIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
        svcIntent.setData(Uri.parse(svcIntent.toUri(Intent.URI_INTENT_SCHEME)));
        rv.setRemoteAdapter(R.id.widgetTaskList, svcIntent);
        rv.setEmptyView(R.id.widgetTaskList, R.id.widgetEmptyState);

        // Template PendingIntent for checkbox toggling inside ListView rows
        Intent toggleTemplate = new Intent(context, TimeBlockWidgetProvider.class);
        toggleTemplate.setAction(ACTION_TOGGLE_TASK);
        int mutFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            mutFlags |= PendingIntent.FLAG_MUTABLE;
        }
        PendingIntent togglePi = PendingIntent.getBroadcast(context, 1001 + appWidgetId, toggleTemplate, mutFlags);
        rv.setPendingIntentTemplate(R.id.widgetTaskList, togglePi);

        // Header click -> open Habitico directly on Time Blocking tab
        Intent openIntent = new Intent(context, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        openIntent.putExtra("open_time_blocking", true);
        int immFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            immFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent openPi = PendingIntent.getActivity(context, 2001 + appWidgetId, openIntent, immFlags);
        rv.setOnClickPendingIntent(R.id.widgetHeaderRow, openPi);
        rv.setOnClickPendingIntent(R.id.widgetEmptyState, openPi);

        // Refresh button click -> pull latest from Firebase cloud & refresh live block immediately
        Intent refreshIntent = new Intent(context, TimeBlockWidgetProvider.class);
        refreshIntent.setAction(ACTION_REFRESH);
        PendingIntent refreshPi = PendingIntent.getBroadcast(context, 3001 + appWidgetId, refreshIntent, immFlags);
        rv.setOnClickPendingIntent(R.id.widgetRefreshBtn, refreshPi);

        mgr.updateAppWidget(appWidgetId, rv);
    }

    public static void scheduleNextTick(Context context) {
        try {
            AppWidgetManager mgr = AppWidgetManager.getInstance(context);
            int[] ids = mgr.getAppWidgetIds(new ComponentName(context, TimeBlockWidgetProvider.class));
            if (ids == null || ids.length == 0) return;

            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;

            Intent tickIntent = new Intent(context, TimeBlockWidgetProvider.class);
            tickIntent.setAction(ACTION_BLOCK_TICK);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(context, 4099, tickIntent, flags);

            long fiveMinFromNow = System.currentTimeMillis() + 5 * 60_000L;
            long targetTime = fiveMinFromNow;
            HabiticoWidgetStore.ResolvedBlock resolved = HabiticoWidgetStore.resolveCurrentBlock(context);
            if (resolved != null && resolved.nextBoundaryMillis > System.currentTimeMillis()) {
                targetTime = Math.min(fiveMinFromNow, resolved.nextBoundaryMillis + 2_000L);
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC, targetTime, pi);
            } else {
                am.set(AlarmManager.RTC, targetTime, pi);
            }
        } catch (Exception ignored) {}
    }

    private static void cancelScheduledTick(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent tickIntent = new Intent(context, TimeBlockWidgetProvider.class);
            tickIntent.setAction(ACTION_BLOCK_TICK);
            int flags = PendingIntent.FLAG_NO_CREATE;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getBroadcast(context, 4099, tickIntent, flags);
            if (pi != null) am.cancel(pi);
        } catch (Exception ignored) {}
    }
}
