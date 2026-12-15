package com.salah.habitico.widget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

public final class HabiticoWidgetStore {
    private static final String PREFS_NAME = "habitico_tb_widget_prefs";
    private static final String KEY_SNAPSHOT = "tb_snapshot_json";
    private static final String KEY_PENDING = "tb_pending_actions_json";
    private static final String KEY_OPEN_TAB = "tb_open_tab";

    private HabiticoWidgetStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void saveSnapshot(Context ctx, String json) {
        if (json == null || json.trim().isEmpty()) return;
        prefs(ctx).edit().putString(KEY_SNAPSHOT, json).apply();
    }

    public static JSONObject loadSnapshot(Context ctx) {
        String raw = prefs(ctx).getString(KEY_SNAPSHOT, null);
        if (raw == null || raw.trim().isEmpty()) return null;
        try {
            return new JSONObject(raw);
        } catch (Exception e) {
            return null;
        }
    }

    public static void setOpenTab(Context ctx, String tabId) {
        prefs(ctx).edit().putString(KEY_OPEN_TAB, tabId == null ? "" : tabId).apply();
    }

    public static String consumeOpenTab(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String val = p.getString(KEY_OPEN_TAB, "");
        if (val != null && !val.isEmpty()) {
            p.edit().remove(KEY_OPEN_TAB).apply();
            return val;
        }
        return "";
    }

    public static String consumePendingActionsJson(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String raw = p.getString(KEY_PENDING, "[]");
        if (raw != null && !raw.equals("[]")) {
            p.edit().putString(KEY_PENDING, "[]").apply();
        }
        return raw == null ? "[]" : raw;
    }

    public static boolean toggleTaskLocallyAndQueue(
            Context ctx,
            String dateStr,
            String blockId,
            String taskId,
            boolean isFixedQuota,
            String ruleId
    ) {
        JSONObject snap = loadSnapshot(ctx);
        if (snap == null) return false;
        try {
            JSONArray blocks = snap.optJSONArray("blocks");
            if (blocks == null) return false;

            boolean found = false;
            boolean newDone = false;
            String snapDate = snap.optString("date", dateStr != null ? dateStr : todayYMD());

            for (int i = 0; i < blocks.length(); i++) {
                JSONObject b = blocks.optJSONObject(i);
                if (b == null) continue;
                if (blockId != null && !blockId.isEmpty() && !blockId.equals(b.optString("id"))) continue;
                JSONArray tasks = b.optJSONArray("tasks");
                if (tasks == null) continue;
                for (int j = 0; j < tasks.length(); j++) {
                    JSONObject t = tasks.optJSONObject(j);
                    if (t == null) continue;
                    boolean match = isFixedQuota
                            ? (t.optBoolean("isFixedQuota", false) && ruleId != null && ruleId.equals(t.optString("ruleId")))
                            : (!t.optBoolean("isFixedQuota", false) && taskId != null && taskId.equals(t.optString("id")));
                    if (match) {
                        newDone = !t.optBoolean("done", false);
                        t.put("done", newDone);
                        found = true;
                        break;
                    }
                }
                if (found) break;
            }

            if (!found) return false;

            snap.put("updatedAt", System.currentTimeMillis());
            saveSnapshot(ctx, snap.toString());

            // Queue pending action (deduplicated per task)
            SharedPreferences p = prefs(ctx);
            JSONArray queue;
            try {
                queue = new JSONArray(p.getString(KEY_PENDING, "[]"));
            } catch (Exception e) {
                queue = new JSONArray();
            }

            JSONArray nextQueue = new JSONArray();
            String matchKey = isFixedQuota ? ("fq:" + ruleId) : ("tk:" + taskId);
            for (int i = 0; i < queue.length(); i++) {
                JSONObject item = queue.optJSONObject(i);
                if (item == null) continue;
                String itemKey = "fixed_quota".equals(item.optString("type"))
                        ? ("fq:" + item.optString("ruleId"))
                        : ("tk:" + item.optString("taskId"));
                if (snapDate.equals(item.optString("dateStr")) && matchKey.equals(itemKey)) {
                    continue; // replace with newest desired state
                }
                nextQueue.put(item);
            }

            JSONObject action = new JSONObject();
            action.put("type", isFixedQuota ? "fixed_quota" : "task");
            action.put("dateStr", snapDate);
            action.put("blockId", blockId != null ? blockId : "");
            action.put("taskId", taskId != null ? taskId : "");
            action.put("ruleId", ruleId != null ? ruleId : "");
            action.put("done", newDone);
            action.put("updatedAt", System.currentTimeMillis());
            nextQueue.put(action);

            p.edit().putString(KEY_PENDING, nextQueue.toString()).apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static class ResolvedBlock {
        public JSONObject block;
        public String dateStr;
        public boolean isLive;
        public boolean isUpcoming;
        public int remainingMinutes;
        public int doneCount;
        public int totalCount;
        public long nextBoundaryMillis;
    }

    public static ResolvedBlock resolveCurrentBlock(Context ctx) {
        JSONObject snap = loadSnapshot(ctx);
        if (snap == null) return null;
        JSONArray blocks = snap.optJSONArray("blocks");
        if (blocks == null || blocks.length() == 0) return null;

        Calendar now = Calendar.getInstance();
        int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);

        JSONObject liveBlock = null;
        int liveRemMin = 0;

        JSONObject nextBlock = null;
        int minDeltaToNext = Integer.MAX_VALUE;

        for (int i = 0; i < blocks.length(); i++) {
            JSONObject b = blocks.optJSONObject(i);
            if (b == null) continue;
            int s = parseMinutes(b.optString("startTime", "00:00"));
            int e = parseMinutes(b.optString("endTime", "00:00"));

            boolean inRange;
            int rem;
            if (e > s) {
                inRange = (nowMin >= s && nowMin < e);
                rem = e - nowMin;
            } else if (e < s) {
                // Crosses midnight (e.g., 22:00 -> 02:00)
                inRange = (nowMin >= s || nowMin < e);
                rem = (nowMin >= s) ? ((1440 - nowMin) + e) : (e - nowMin);
            } else {
                inRange = false;
                rem = 0;
            }

            if (inRange) {
                liveBlock = b;
                liveRemMin = Math.max(0, rem);
                break;
            }

            int delta = s - nowMin;
            if (delta < 0) delta += 1440;
            if (delta < minDeltaToNext) {
                minDeltaToNext = delta;
                nextBlock = b;
            }
        }

        ResolvedBlock res = new ResolvedBlock();
        res.dateStr = snap.optString("date", todayYMD());
        if (liveBlock != null) {
            res.block = liveBlock;
            res.isLive = true;
            res.isUpcoming = false;
            res.remainingMinutes = liveRemMin;
            res.nextBoundaryMillis = System.currentTimeMillis() + Math.max(60_000L, liveRemMin * 60_000L);
        } else {
            res.block = (nextBlock != null) ? nextBlock : blocks.optJSONObject(0);
            res.isLive = false;
            res.isUpcoming = true;
            res.remainingMinutes = (minDeltaToNext == Integer.MAX_VALUE) ? 0 : minDeltaToNext;
            res.nextBoundaryMillis = System.currentTimeMillis() + Math.max(60_000L, res.remainingMinutes * 60_000L);
        }

        JSONArray tasks = res.block != null ? res.block.optJSONArray("tasks") : null;
        int total = tasks != null ? tasks.length() : 0;
        int done = 0;
        if (tasks != null) {
            for (int i = 0; i < tasks.length(); i++) {
                JSONObject t = tasks.optJSONObject(i);
                if (t != null && t.optBoolean("done", false)) done++;
            }
        }
        res.totalCount = total;
        res.doneCount = done;
        return res;
    }

    public static int parseMinutes(String hhmm) {
        if (hhmm == null || !hhmm.contains(":")) return 0;
        try {
            String[] parts = hhmm.trim().split(":");
            int h = Integer.parseInt(parts[0].trim());
            int m = Integer.parseInt(parts[1].trim());
            return Math.max(0, Math.min(1439, h * 60 + m));
        } catch (Exception e) {
            return 0;
        }
    }

    public static String formatTime12Ar(String hhmm) {
        if (hhmm == null || !hhmm.contains(":")) return hhmm == null ? "" : hhmm;
        try {
            String[] parts = hhmm.trim().split(":");
            int hRaw = Integer.parseInt(parts[0].trim());
            int mRaw = Integer.parseInt(parts[1].trim());
            String period = hRaw >= 12 ? "م" : "ص";
            int h12 = hRaw % 12;
            if (h12 == 0) h12 = 12;
            return String.format(Locale.US, "%d:%02d %s", h12, mRaw, period);
        } catch (Exception e) {
            return hhmm;
        }
    }

    public static String formatRemainingAr(int minutes, boolean isLive) {
        int m = Math.max(0, minutes);
        String prefix = isLive ? "باقي " : "يبدأ بعد ";
        if (m <= 0) return isLive ? "أقل من دقيقة" : "الآن";
        int h = m / 60;
        int rem = m % 60;
        if (h == 0) return prefix + rem + " د";
        if (rem == 0) return prefix + h + " س";
        return prefix + h + " س " + rem + " د";
    }

    public static String formatDurationShortAr(int minutes) {
        int m = Math.max(0, minutes);
        if (m <= 0) return "";
        int h = m / 60;
        int rem = m % 60;
        if (h == 0) return m + " د";
        if (rem == 0) return h + " س";
        return h + " س " + rem + " د";
    }

    public static String todayYMD() {
        Calendar c = Calendar.getInstance();
        return String.format(Locale.US, "%04d-%02d-%02d",
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH));
    }
}
