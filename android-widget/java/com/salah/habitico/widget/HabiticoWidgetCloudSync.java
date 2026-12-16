package com.salah.habitico.widget;

import android.content.BroadcastReceiver;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class HabiticoWidgetCloudSync {
    private static final String STORAGE_K = "habitico_production_v1";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private HabiticoWidgetCloudSync() {}

    public static void syncAsync(final Context ctx, final boolean pushPending, final BroadcastReceiver.PendingResult pendingResult) {
        final Context appCtx = ctx.getApplicationContext();
        EXECUTOR.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    syncNowBlocking(appCtx, pushPending);
                } catch (Exception ignored) {
                } finally {
                    if (pendingResult != null) {
                        try {
                            pendingResult.finish();
                        } catch (Exception ignored) {}
                    }
                }
            }
        });
    }

    public static boolean syncNowBlocking(Context ctx, boolean pushPending) {
        Context appCtx = ctx.getApplicationContext();
        String endpoint = HabiticoWidgetStore.getFirebaseEndpoint(appCtx);
        if (endpoint == null || endpoint.isEmpty()) {
            return false;
        }

        try {
            // 1. Fetch latest cloud snapshot from Firebase Realtime DB
            String getUrl = endpoint + "?t=" + System.currentTimeMillis();
            String remoteRaw = httpGet(getUrl);
            if (remoteRaw == null || remoteRaw.trim().isEmpty() || "null".equals(remoteRaw.trim())) {
                if (pushPending && HabiticoWidgetStore.hasPendingCloudActions(appCtx)) {
                    WidgetSyncJobService.scheduleRetry(appCtx);
                }
                return false;
            }

            JSONObject remoteObj = new JSONObject(remoteRaw);
            JSONObject payloadObj = null;
            if (remoteObj.has("payloadStr") && !remoteObj.isNull("payloadStr")) {
                payloadObj = new JSONObject(remoteObj.getString("payloadStr"));
            } else if (remoteObj.has("payload") && !remoteObj.isNull("payload")) {
                payloadObj = remoteObj.getJSONObject("payload");
            }
            if (payloadObj == null || !payloadObj.has(STORAGE_K)) {
                return false;
            }

            JSONObject stateObj = new JSONObject(payloadObj.getString(STORAGE_K));
            JSONArray pending = HabiticoWidgetStore.getPendingCloudActions(appCtx);

            boolean cloudModified = false;
            long maxAppliedTs = 0L;

            if (pending.length() > 0) {
                JSONObject tb = stateObj.optJSONObject("timeBlocking");
                if (tb == null) {
                    tb = new JSONObject();
                    stateObj.put("timeBlocking", tb);
                }

                for (int i = 0; i < pending.length(); i++) {
                    JSONObject act = pending.optJSONObject(i);
                    if (act == null) continue;
                    String type = act.optString("type", "task");
                    String dateStr = act.optString("dateStr", "");
                    boolean desiredDone = act.optBoolean("done", false);
                    long actTs = act.optLong("updatedAt", System.currentTimeMillis());
                    if (actTs > maxAppliedTs) maxAppliedTs = actTs;

                    if ("fixed_quota".equals(type)) {
                        String ruleId = act.optString("ruleId", "");
                        if (dateStr.isEmpty() || ruleId.isEmpty()) continue;
                        JSONObject allOvs = tb.optJSONObject("fixedQuotaOverrides");
                        if (allOvs == null) {
                            allOvs = new JSONObject();
                            tb.put("fixedQuotaOverrides", allOvs);
                        }
                        JSONObject dayOvs = allOvs.optJSONObject(dateStr);
                        if (dayOvs == null) {
                            dayOvs = new JSONObject();
                            allOvs.put(dateStr, dayOvs);
                        }
                        JSONObject ov = dayOvs.optJSONObject(ruleId);
                        if (ov == null) {
                            ov = new JSONObject();
                            dayOvs.put(ruleId, ov);
                        }
                        long remoteOvTs = Math.max(ov.optLong("updatedAt", 0L), ov.optLong("doneAt", 0L));
                        if (actTs >= remoteOvTs && ov.optBoolean("done", false) != desiredDone) {
                            ov.put("done", desiredDone);
                            ov.put("updatedAt", actTs);
                            if (desiredDone) {
                                ov.put("doneAt", actTs);
                            } else {
                                ov.remove("doneAt");
                            }
                            cloudModified = true;
                        }
                    } else {
                        String blockId = act.optString("blockId", "");
                        String taskId = act.optString("taskId", "");
                        if (dateStr.isEmpty() || taskId.isEmpty()) continue;
                        JSONObject daysTasks = tb.optJSONObject("daysTasks");
                        if (daysTasks == null) continue;
                        JSONObject dayMap = daysTasks.optJSONObject(dateStr);
                        if (dayMap == null) continue;

                        JSONObject foundTask = findTaskInDay(dayMap, blockId, taskId);
                        if (foundTask != null) {
                            long remoteTaskTs = Math.max(foundTask.optLong("updatedAt", 0L), foundTask.optLong("createdAt", 0L));
                            if (actTs >= remoteTaskTs && foundTask.optBoolean("done", false) != desiredDone) {
                                foundTask.put("done", desiredDone);
                                foundTask.put("updatedAt", actTs);
                                cloudModified = true;
                            }
                        }
                    }
                }

                if (cloudModified) {
                    payloadObj.put(STORAGE_K, stateObj.toString());
                    JSONObject putBody = new JSONObject();
                    putBody.put("updatedAt", System.currentTimeMillis());
                    putBody.put("deviceId", HabiticoWidgetStore.getDeviceId(appCtx));
                    putBody.put("payloadStr", payloadObj.toString());

                    boolean putOk = httpPut(endpoint, putBody.toString());
                    if (!putOk) {
                        WidgetSyncJobService.scheduleRetry(appCtx);
                        return false;
                    }
                }

                // Clear all pending cloud actions that were reconciled with cloud
                if (maxAppliedTs > 0L) {
                    HabiticoWidgetStore.clearPendingCloudActionsUpTo(appCtx, maxAppliedTs);
                }
                if (!HabiticoWidgetStore.hasPendingCloudActions(appCtx)) {
                    WidgetSyncJobService.cancelRetry(appCtx);
                }
            }

            // 2. Refresh local widget snapshot directly from the merged cloud state
            if (HabiticoWidgetStore.buildAndSaveSnapshotFromCloudState(appCtx, stateObj)) {
                TimeBlockWidgetProvider.updateAllWidgets(appCtx);
                TimeBlockWidgetProvider.scheduleNextTick(appCtx);
            }
            return true;
        } catch (Exception e) {
            if (HabiticoWidgetStore.hasPendingCloudActions(appCtx)) {
                WidgetSyncJobService.scheduleRetry(appCtx);
            }
            return false;
        }
    }

    private static JSONObject findTaskInDay(JSONObject dayMap, String preferredBlockId, String taskId) {
        if (preferredBlockId != null && !preferredBlockId.isEmpty()) {
            JSONArray arr = dayMap.optJSONArray(preferredBlockId);
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject t = arr.optJSONObject(i);
                    if (t != null && taskId.equals(t.optString("id"))) return t;
                }
            }
        }
        // Fallback: search all blocks in that day in case the task was moved on the other device
        JSONArray names = dayMap.names();
        if (names != null) {
            for (int b = 0; b < names.length(); b++) {
                String bid = names.optString(b, "");
                JSONArray arr = dayMap.optJSONArray(bid);
                if (arr == null) continue;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject t = arr.optJSONObject(i);
                    if (t != null && taskId.equals(t.optString("id"))) return t;
                }
            }
        }
        return null;
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(10000);
            conn.setUseCaches(false);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) return null;
            InputStream is = conn.getInputStream();
            BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();
            return sb.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static boolean httpPut(String urlStr, String jsonBody) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("PUT");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            conn.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = conn.getOutputStream();
            os.write(bytes);
            os.flush();
            os.close();
            int code = conn.getResponseCode();
            return code >= 200 && code < 300;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
