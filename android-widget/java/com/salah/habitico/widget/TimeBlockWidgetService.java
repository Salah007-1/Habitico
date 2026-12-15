package com.salah.habitico.widget;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;
import android.widget.RemoteViews;
import android.widget.RemoteViewsService;

import com.salah.habitico.R;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class TimeBlockWidgetService extends RemoteViewsService {

    @Override
    public RemoteViewsFactory onGetViewFactory(Intent intent) {
        return new TimeBlockRemoteViewsFactory(this.getApplicationContext());
    }

    private static class TaskItem {
        String dateStr;
        String blockId;
        String id;
        String ruleId;
        String title;
        String priority;
        String reminderTime;
        String quotaTitle;
        int estMin;
        boolean done;
        boolean isReminder;
        boolean isFixedQuota;
    }

    private static class TimeBlockRemoteViewsFactory implements RemoteViewsFactory {
        private final Context context;
        private final List<TaskItem> items = new ArrayList<>();

        TimeBlockRemoteViewsFactory(Context ctx) {
            this.context = ctx;
        }

        @Override
        public void onCreate() {}

        @Override
        public void onDataSetChanged() {
            items.clear();
            HabiticoWidgetStore.ResolvedBlock resolved = HabiticoWidgetStore.resolveCurrentBlock(context);
            if (resolved == null || resolved.block == null) return;
            JSONArray arr = resolved.block.optJSONArray("tasks");
            if (arr == null) return;
            String blockId = resolved.block.optString("id", "");
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                TaskItem it = new TaskItem();
                it.dateStr = resolved.dateStr;
                it.blockId = blockId;
                it.id = o.optString("id", "");
                it.ruleId = o.optString("ruleId", "");
                it.title = o.optString("title", "");
                it.priority = o.optString("priority", "main");
                it.reminderTime = o.optString("reminderTime", "");
                it.quotaTitle = o.optString("quotaTitle", "");
                it.estMin = o.optInt("estMin", 0);
                it.done = o.optBoolean("done", false);
                it.isReminder = o.optBoolean("reminder", false);
                it.isFixedQuota = o.optBoolean("isFixedQuota", false);
                items.add(it);
            }
        }

        @Override
        public void onDestroy() {
            items.clear();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public RemoteViews getViewAt(int position) {
            if (position < 0 || position >= items.size()) return null;
            TaskItem it = items.get(position);
            RemoteViews rv = new RemoteViews(context.getPackageName(), R.layout.widget_tb_task_item);

            // Signature color identity for the 4 task types:
            // 1. Fixed Quota (Emerald-Gold)
            // 2. Reminder (Soft Orchid)
            // 3. Nice to Have (Muted Slate-Teal)
            // 4. Must / Main (Warm Amber-Gold)
            int accentColor;
            int titleColor;
            int checkDrawable;
            String badgeText = "";
            int badgeColor;

            String durShort = HabiticoWidgetStore.formatDurationShortAr(it.estMin);

            if (it.isFixedQuota) {
                accentColor = Color.parseColor("#10B981");
                titleColor = it.done ? Color.parseColor("#80A7F3D0") : Color.parseColor("#ECFDF5");
                checkDrawable = it.done ? R.drawable.ic_tb_check_quota_on : R.drawable.ic_tb_check_quota_off;
                badgeText = durShort.isEmpty() ? "🔁 ثابت" : ("🔁 " + durShort);
                badgeColor = Color.parseColor("#FDE68A");
            } else if (it.isReminder) {
                accentColor = Color.parseColor("#E879F9");
                titleColor = it.done ? Color.parseColor("#80F5D0FE") : Color.parseColor("#FDF4FF");
                checkDrawable = it.done ? R.drawable.ic_tb_check_reminder_on : R.drawable.ic_tb_check_reminder_off;
                String remT = HabiticoWidgetStore.formatTime12Ar(it.reminderTime);
                badgeText = remT.isEmpty() ? "⏰ تذكير" : ("⏰ " + remT);
                badgeColor = Color.parseColor("#F5D0FE");
            } else if ("nice".equals(it.priority)) {
                accentColor = Color.parseColor("#64748B");
                titleColor = it.done ? Color.parseColor("#7094A3B8") : Color.parseColor("#CBD5E1");
                checkDrawable = it.done ? R.drawable.ic_tb_check_nice_on : R.drawable.ic_tb_check_nice_off;
                badgeText = durShort.isEmpty() ? "إضافي" : ("إضافي • " + durShort);
                badgeColor = Color.parseColor("#94A3B8");
            } else {
                accentColor = Color.parseColor("#F59E0B");
                titleColor = it.done ? Color.parseColor("#80FDE68A") : Color.parseColor("#FEFCE8");
                checkDrawable = it.done ? R.drawable.ic_tb_check_must_on : R.drawable.ic_tb_check_must_off;
                badgeText = durShort.isEmpty() ? "" : ("⏱ " + durShort);
                badgeColor = Color.parseColor("#FCD34D");
            }

            rv.setInt(R.id.taskAccentBar, "setBackgroundColor", accentColor);
            rv.setImageViewResource(R.id.taskCheckIcon, checkDrawable);
            rv.setTextViewText(R.id.taskTitle, it.title);
            rv.setTextColor(R.id.taskTitle, titleColor);

            if (it.done) {
                rv.setInt(R.id.taskTitle, "setPaintFlags", Paint.STRIKE_THRU_TEXT_FLAG | Paint.ANTI_ALIAS_FLAG);
            } else {
                rv.setInt(R.id.taskTitle, "setPaintFlags", Paint.ANTI_ALIAS_FLAG);
            }

            if (badgeText != null && !badgeText.isEmpty()) {
                rv.setViewVisibility(R.id.taskMetaBadge, View.VISIBLE);
                rv.setTextViewText(R.id.taskMetaBadge, badgeText);
                rv.setTextColor(R.id.taskMetaBadge, it.done ? Color.parseColor("#70CBD5E1") : badgeColor);
            } else {
                rv.setViewVisibility(R.id.taskMetaBadge, View.GONE);
            }

            // Fill-in intent for interactive Check directly from Home Screen
            Intent fillIntent = new Intent();
            fillIntent.putExtra(TimeBlockWidgetProvider.EXTRA_DATE_STR, it.dateStr);
            fillIntent.putExtra(TimeBlockWidgetProvider.EXTRA_BLOCK_ID, it.blockId);
            fillIntent.putExtra(TimeBlockWidgetProvider.EXTRA_TASK_ID, it.id);
            fillIntent.putExtra(TimeBlockWidgetProvider.EXTRA_IS_FIXED_QUOTA, it.isFixedQuota);
            fillIntent.putExtra(TimeBlockWidgetProvider.EXTRA_RULE_ID, it.ruleId);
            rv.setOnClickFillInIntent(R.id.widgetTaskRowRoot, fillIntent);

            return rv;
        }

        @Override
        public RemoteViews getLoadingView() { return null; }

        @Override
        public int getViewTypeCount() { return 1; }

        @Override
        public long getItemId(int position) { return position; }

        @Override
        public boolean hasStableIds() { return false; }
    }
}
