package com.salah.habitico.widget;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class HabiticoWidgetStore {
    private static final String PREFS_NAME = "habitico_tb_widget_prefs";
    private static final String KEY_SNAPSHOT = "tb_snapshot_json";
    private static final String KEY_PENDING = "tb_pending_actions_json";
    private static final String KEY_PENDING_CLOUD = "tb_pending_cloud_actions_json";
    private static final String KEY_OPEN_TAB = "tb_open_tab";
    private static final String KEY_FB_URL = "fb_sync_url";
    private static final String KEY_FB_SECRET = "fb_sync_secret";
    private static final String KEY_FB_DEVICE_ID = "fb_sync_device_id";

    private HabiticoWidgetStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static void saveSyncConfig(Context ctx, String url, String secret, String deviceId) {
        SharedPreferences.Editor ed = prefs(ctx).edit();
        ed.putString(KEY_FB_URL, url == null ? "" : url.trim());
        ed.putString(KEY_FB_SECRET, secret == null ? "" : secret.trim());
        if (deviceId != null && !deviceId.trim().isEmpty()) {
            ed.putString(KEY_FB_DEVICE_ID, deviceId.trim());
        }
        ed.apply();
    }

    public static String getFirebaseEndpoint(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String url = p.getString(KEY_FB_URL, "");
        String secret = p.getString(KEY_FB_SECRET, "");
        if (url == null || secret == null) return null;
        url = url.trim();
        secret = secret.trim();
        if (url.isEmpty() || secret.isEmpty()) return null;
        String base = url.replaceAll("/+$", "");
        String cleanRoom = secret.replaceAll("[.#$\\[\\]/]", "_");
        try {
            String encoded = URLEncoder.encode(cleanRoom, "UTF-8").replace("+", "%20");
            return base + "/habitico_rooms/" + encoded + ".json";
        } catch (Exception e) {
            return null;
        }
    }

    public static String getDeviceId(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String id = p.getString(KEY_FB_DEVICE_ID, "");
        if (id == null || id.trim().isEmpty()) {
            id = "widget_" + Long.toString(System.currentTimeMillis(), 36);
            p.edit().putString(KEY_FB_DEVICE_ID, id).apply();
        }
        return id;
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

    public static synchronized String consumePendingActionsJson(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String raw = p.getString(KEY_PENDING, "[]");
        if (raw != null && !raw.equals("[]")) {
            p.edit().putString(KEY_PENDING, "[]").apply();
        }
        return raw == null ? "[]" : raw;
    }

    public static synchronized JSONArray getPendingCloudActions(Context ctx) {
        String raw = prefs(ctx).getString(KEY_PENDING_CLOUD, "[]");
        try {
            return new JSONArray(raw == null ? "[]" : raw);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    public static synchronized boolean hasPendingCloudActions(Context ctx) {
        return getPendingCloudActions(ctx).length() > 0;
    }

    public static synchronized void clearPendingCloudActionsUpTo(Context ctx, long maxSyncedTs) {
        JSONArray current = getPendingCloudActions(ctx);
        if (current.length() == 0) return;
        JSONArray remaining = new JSONArray();
        for (int i = 0; i < current.length(); i++) {
            JSONObject item = current.optJSONObject(i);
            if (item == null) continue;
            if (item.optLong("updatedAt", 0L) > maxSyncedTs) {
                remaining.put(item);
            }
        }
        prefs(ctx).edit().putString(KEY_PENDING_CLOUD, remaining.toString()).apply();
    }

    private static JSONArray upsertPendingAction(JSONArray queue, JSONObject action) {
        JSONArray nextQueue = new JSONArray();
        String dateStr = action.optString("dateStr", "");
        String matchKey = "fixed_quota".equals(action.optString("type"))
                ? ("fq:" + action.optString("ruleId"))
                : ("tk:" + action.optString("taskId"));
        for (int i = 0; i < queue.length(); i++) {
            JSONObject item = queue.optJSONObject(i);
            if (item == null) continue;
            String itemKey = "fixed_quota".equals(item.optString("type"))
                    ? ("fq:" + item.optString("ruleId"))
                    : ("tk:" + item.optString("taskId"));
            if (dateStr.equals(item.optString("dateStr")) && matchKey.equals(itemKey)) {
                continue;
            }
            nextQueue.put(item);
        }
        nextQueue.put(action);
        return nextQueue;
    }

    private static Boolean toggleInBlocksArray(
            JSONArray blocks,
            String blockId,
            String taskId,
            boolean isFixedQuota,
            String ruleId,
            Boolean forcedValue
    ) throws Exception {
        if (blocks == null) return null;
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
                    boolean nextDone = (forcedValue != null) ? forcedValue : !t.optBoolean("done", false);
                    t.put("done", nextDone);
                    return nextDone;
                }
            }
        }
        return null;
    }

    public static synchronized boolean toggleTaskLocallyAndQueue(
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
            String snapDate = (dateStr != null && !dateStr.isEmpty())
                    ? dateStr
                    : snap.optString("date", todayYMD());

            JSONObject daysObj = snap.optJSONObject("days");
            JSONArray targetBlocks = (daysObj != null) ? daysObj.optJSONArray(snapDate) : null;
            Boolean toggledVal = null;

            if (targetBlocks != null) {
                toggledVal = toggleInBlocksArray(targetBlocks, blockId, taskId, isFixedQuota, ruleId, null);
                // Keep legacy top-level blocks in sync when toggling snapshot's primary date
                if (toggledVal != null && snapDate.equals(snap.optString("date", ""))) {
                    toggleInBlocksArray(snap.optJSONArray("blocks"), blockId, taskId, isFixedQuota, ruleId, toggledVal);
                }
            } else if (snapDate.equals(snap.optString("date", ""))) {
                toggledVal = toggleInBlocksArray(snap.optJSONArray("blocks"), blockId, taskId, isFixedQuota, ruleId, null);
            }

            if (toggledVal == null) return false;
            boolean newDone = toggledVal;

            long nowTs = System.currentTimeMillis();
            snap.put("updatedAt", nowTs);
            saveSnapshot(ctx, snap.toString());

            JSONObject action = new JSONObject();
            action.put("type", isFixedQuota ? "fixed_quota" : "task");
            action.put("dateStr", snapDate);
            action.put("blockId", blockId != null ? blockId : "");
            action.put("taskId", taskId != null ? taskId : "");
            action.put("ruleId", ruleId != null ? ruleId : "");
            action.put("done", newDone);
            action.put("updatedAt", nowTs);

            SharedPreferences p = prefs(ctx);
            JSONArray webQueue;
            try {
                webQueue = new JSONArray(p.getString(KEY_PENDING, "[]"));
            } catch (Exception e) {
                webQueue = new JSONArray();
            }
            JSONArray nextWebQueue = upsertPendingAction(webQueue, action);

            JSONArray cloudQueue = getPendingCloudActions(ctx);
            JSONArray nextCloudQueue = upsertPendingAction(cloudQueue, action);

            p.edit()
                    .putString(KEY_PENDING, nextWebQueue.toString())
                    .putString(KEY_PENDING_CLOUD, nextCloudQueue.toString())
                    .apply();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static JSONArray buildBlocksForDateFromCloud(
            List<JSONObject> sortedBlocks,
            JSONObject daysTasks,
            JSONArray fixedRules,
            JSONObject fixedOvsAll,
            Map<String, JSONObject> quotaById,
            JSONArray pendingCloud,
            String dateStr
    ) throws Exception {
        JSONObject dayMap = (daysTasks != null) ? daysTasks.optJSONObject(dateStr) : null;
        JSONObject dayOvs = (fixedOvsAll != null) ? fixedOvsAll.optJSONObject(dateStr) : null;

        Map<String, Boolean> pendingTaskDone = new HashMap<>();
        Map<String, Boolean> pendingFqDone = new HashMap<>();
        if (pendingCloud != null) {
            for (int i = 0; i < pendingCloud.length(); i++) {
                JSONObject a = pendingCloud.optJSONObject(i);
                if (a == null || !dateStr.equals(a.optString("dateStr"))) continue;
                if ("fixed_quota".equals(a.optString("type"))) {
                    pendingFqDone.put(a.optString("ruleId"), a.optBoolean("done", false));
                } else {
                    pendingTaskDone.put(a.optString("taskId"), a.optBoolean("done", false));
                }
            }
        }

        JSONArray outBlocks = new JSONArray();
        for (JSONObject b : sortedBlocks) {
            String blockId = b.optString("id", "");
            String theme = b.optString("theme", "fajr");
            String startTime = b.optString("startTime", "00:00");
            String endTime = b.optString("endTime", "00:00");

            JSONArray outTasks = new JSONArray();

            if (fixedRules != null) {
                for (int r = 0; r < fixedRules.length(); r++) {
                    JSONObject rule = fixedRules.optJSONObject(r);
                    if (rule == null) continue;
                    String ruleId = rule.optString("id", "");
                    if (ruleId.isEmpty()) continue;
                    JSONObject ov = (dayOvs != null) ? dayOvs.optJSONObject(ruleId) : null;
                    if (ov != null && ov.optBoolean("skipped", false)) continue;
                    String effBlockId = (ov != null && !ov.optString("blockId", "").isEmpty())
                            ? ov.optString("blockId")
                            : rule.optString("blockId", "");
                    if (!blockId.equals(effBlockId)) continue;

                    JSONObject q = quotaById.get(rule.optString("quotaId", ""));
                    int effEstMin = (ov != null && ov.optInt("estMin", 0) > 0)
                            ? ov.optInt("estMin")
                            : rule.optInt("estMin", 30);
                    boolean done = ov != null && ov.optBoolean("done", false);
                    if (pendingFqDone.containsKey(ruleId)) {
                        done = Boolean.TRUE.equals(pendingFqDone.get(ruleId));
                    }

                    JSONObject ft = new JSONObject();
                    ft.put("id", "fqinst:" + ruleId);
                    ft.put("isFixedQuota", true);
                    ft.put("ruleId", ruleId);
                    ft.put("quotaTitle", q != null ? q.optString("title", rule.optString("title", "")) : rule.optString("quotaTitle", rule.optString("title", "")));
                    ft.put("title", rule.optString("title", q != null ? q.optString("title", "حصة ثابتة") : "حصة ثابتة"));
                    ft.put("priority", "main");
                    ft.put("reminder", false);
                    ft.put("reminderTime", startTime);
                    ft.put("estMin", effEstMin);
                    ft.put("done", done);
                    outTasks.put(ft);
                }
            }

            JSONArray regTasks = (dayMap != null) ? dayMap.optJSONArray(blockId) : null;
            if (regTasks != null) {
                for (int j = 0; j < regTasks.length(); j++) {
                    JSONObject t = regTasks.optJSONObject(j);
                    if (t == null) continue;
                    String tid = t.optString("id", "");
                    boolean done = t.optBoolean("done", false);
                    if (pendingTaskDone.containsKey(tid)) {
                        done = Boolean.TRUE.equals(pendingTaskDone.get(tid));
                    }
                    JSONObject nt = new JSONObject();
                    nt.put("id", tid);
                    nt.put("isFixedQuota", false);
                    nt.put("ruleId", "");
                    nt.put("quotaTitle", "");
                    nt.put("title", t.optString("title", ""));
                    nt.put("priority", "nice".equals(t.optString("priority")) ? "nice" : "main");
                    nt.put("reminder", t.optBoolean("reminder", false));
                    nt.put("reminderTime", t.optString("reminderTime", startTime));
                    nt.put("estMin", t.optInt("estMin", 0));
                    nt.put("done", done);
                    outTasks.put(nt);
                }
            }

            JSONObject nb = new JSONObject();
            nb.put("id", blockId);
            nb.put("name", b.optString("name", ""));
            nb.put("theme", theme);
            nb.put("icon", iconForTheme(theme));
            nb.put("startTime", startTime);
            nb.put("endTime", endTime);
            nb.put("tasks", outTasks);
            outBlocks.put(nb);
        }
        return outBlocks;
    }

    public static synchronized boolean buildAndSaveSnapshotFromCloudState(Context ctx, JSONObject stateObj) {
        if (stateObj == null) return false;
        try {
            JSONObject tb = stateObj.optJSONObject("timeBlocking");
            if (tb == null) return false;
            JSONArray rawBlocks = tb.optJSONArray("blocks");
            if (rawBlocks == null) return false;

            String today = todayYMD();
            String tomorrow = tomorrowYMD();
            JSONObject daysTasks = tb.optJSONObject("daysTasks");
            JSONArray fixedRules = tb.optJSONArray("fixedQuotaRules");
            JSONObject fixedOvsAll = tb.optJSONObject("fixedQuotaOverrides");
            JSONArray weeklyQuotas = stateObj.optJSONArray("weeklyFixedQuotas");

            Map<String, JSONObject> quotaById = new HashMap<>();
            if (weeklyQuotas != null) {
                for (int i = 0; i < weeklyQuotas.length(); i++) {
                    JSONObject q = weeklyQuotas.optJSONObject(i);
                    if (q != null && !q.optString("id", "").isEmpty()) {
                        quotaById.put(q.optString("id"), q);
                    }
                }
            }

            List<JSONObject> sortedBlocks = new ArrayList<>();
            for (int i = 0; i < rawBlocks.length(); i++) {
                JSONObject b = rawBlocks.optJSONObject(i);
                if (b != null) sortedBlocks.add(b);
            }
            Collections.sort(sortedBlocks, new Comparator<JSONObject>() {
                @Override
                public int compare(JSONObject a, JSONObject b) {
                    return Integer.compare(
                            parseMinutes(a.optString("startTime", "00:00")),
                            parseMinutes(b.optString("startTime", "00:00"))
                    );
                }
            });

            JSONArray pendingCloud = getPendingCloudActions(ctx);
            JSONArray todayBlocks = buildBlocksForDateFromCloud(
                    sortedBlocks, daysTasks, fixedRules, fixedOvsAll, quotaById, pendingCloud, today);
            JSONArray tomorrowBlocks = buildBlocksForDateFromCloud(
                    sortedBlocks, daysTasks, fixedRules, fixedOvsAll, quotaById, pendingCloud, tomorrow);

            JSONObject daysObj = new JSONObject();
            daysObj.put(today, todayBlocks);
            daysObj.put(tomorrow, tomorrowBlocks);

            JSONObject snap = new JSONObject();
            snap.put("date", today);
            snap.put("tomorrowDate", tomorrow);
            snap.put("updatedAt", System.currentTimeMillis());
            snap.put("blocks", todayBlocks);
            snap.put("days", daysObj);
            saveSnapshot(ctx, snap.toString());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String iconForTheme(String theme) {
        if ("fajr".equals(theme)) return "🌅";
        if ("dhuhr".equals(theme)) return "☀️";
        if ("asr".equals(theme)) return "🌿";
        if ("maghrib".equals(theme)) return "🌇";
        if ("isha".equals(theme)) return "🌌";
        if ("rose".equals(theme)) return "🌸";
        return "⏱️";
    }

    public static class ResolvedBlock {
        public JSONObject block;
        public String dateStr;
        public boolean isLive;
        public boolean isUpcoming;
        public boolean isTomorrow;
        public int remainingMinutes;
        public int doneCount;
        public int totalCount;
        public long nextBoundaryMillis;
    }

    private static JSONObject findEarliestBlock(JSONArray blocks) {
        if (blocks == null || blocks.length() == 0) return null;
        JSONObject earliest = null;
        int minStart = Integer.MAX_VALUE;
        for (int i = 0; i < blocks.length(); i++) {
            JSONObject b = blocks.optJSONObject(i);
            if (b == null) continue;
            int s = parseMinutes(b.optString("startTime", "00:00"));
            if (s < minStart) {
                minStart = s;
                earliest = b;
            }
        }
        return earliest != null ? earliest : blocks.optJSONObject(0);
    }

    public static ResolvedBlock resolveCurrentBlock(Context ctx) {
        JSONObject snap = loadSnapshot(ctx);
        if (snap == null) return null;

        String todayStr = todayYMD();
        String tomorrowStr = tomorrowYMD();
        JSONObject daysObj = snap.optJSONObject("days");

        JSONArray todayBlocks = (daysObj != null && daysObj.optJSONArray(todayStr) != null)
                ? daysObj.optJSONArray(todayStr)
                : snap.optJSONArray("blocks");
        if (todayBlocks == null || todayBlocks.length() == 0) return null;

        JSONArray tomorrowBlocks = (daysObj != null) ? daysObj.optJSONArray(tomorrowStr) : null;

        Calendar now = Calendar.getInstance();
        int nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE);

        JSONObject liveBlock = null;
        int liveRemMin = 0;

        JSONObject nextTodayBlock = null;
        int minDeltaToday = Integer.MAX_VALUE;

        for (int i = 0; i < todayBlocks.length(); i++) {
            JSONObject b = todayBlocks.optJSONObject(i);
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

            // Only consider blocks that still start LATER TODAY (strictly s > nowMin)
            if (s > nowMin) {
                int delta = s - nowMin;
                if (delta < minDeltaToday) {
                    minDeltaToday = delta;
                    nextTodayBlock = b;
                }
            }
        }

        ResolvedBlock res = new ResolvedBlock();
        if (liveBlock != null) {
            res.block = liveBlock;
            res.dateStr = todayStr;
            res.isLive = true;
            res.isUpcoming = false;
            res.isTomorrow = false;
            res.remainingMinutes = liveRemMin;
            res.nextBoundaryMillis = System.currentTimeMillis() + Math.max(60_000L, liveRemMin * 60_000L);
        } else if (nextTodayBlock != null) {
            res.block = nextTodayBlock;
            res.dateStr = todayStr;
            res.isLive = false;
            res.isUpcoming = true;
            res.isTomorrow = false;
            res.remainingMinutes = minDeltaToday;
            res.nextBoundaryMillis = System.currentTimeMillis() + Math.max(60_000L, minDeltaToday * 60_000L);
        } else {
            // Past the end of today's last block -> show TOMORROW'S first block with tomorrow's tasks!
            JSONObject firstTomorrow = findEarliestBlock(tomorrowBlocks);
            if (firstTomorrow == null) {
                // Fallback if snapshot predates multi-day support: clone earliest block structure with empty tasks
                JSONObject tmpl = findEarliestBlock(todayBlocks);
                if (tmpl != null) {
                    try {
                        firstTomorrow = new JSONObject(tmpl.toString());
                        firstTomorrow.put("tasks", new JSONArray());
                    } catch (Exception e) {
                        firstTomorrow = tmpl;
                    }
                }
            }
            int firstStart = firstTomorrow != null ? parseMinutes(firstTomorrow.optString("startTime", "00:00")) : 0;
            int waitMin = (1440 - nowMin) + firstStart;

            res.block = firstTomorrow;
            res.dateStr = tomorrowStr;
            res.isLive = false;
            res.isUpcoming = true;
            res.isTomorrow = true;
            res.remainingMinutes = Math.max(0, waitMin);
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
        return formatRemainingAr(minutes, isLive, false);
    }

    public static String formatRemainingAr(int minutes, boolean isLive, boolean isTomorrow) {
        int m = Math.max(0, minutes);
        String prefix = isLive ? "باقي " : (isTomorrow ? "غداً • بعد " : "يبدأ بعد ");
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
        return offsetYMD(0);
    }

    public static String tomorrowYMD() {
        return offsetYMD(1);
    }

    private static String offsetYMD(int dayOffset) {
        Calendar c = Calendar.getInstance();
        if (dayOffset != 0) c.add(Calendar.DAY_OF_YEAR, dayOffset);
        return String.format(Locale.US, "%04d-%02d-%02d",
                c.get(Calendar.YEAR),
                c.get(Calendar.MONTH) + 1,
                c.get(Calendar.DAY_OF_MONTH));
    }
}
