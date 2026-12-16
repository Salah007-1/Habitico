package com.salah.habitico;

import android.content.Intent;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import com.getcapacitor.BridgeActivity;
import com.getcapacitor.WebViewListener;
import com.salah.habitico.widget.HabiticoWidgetStore;
import com.salah.habitico.widget.TimeBlockWidgetProvider;

public class MainActivity extends BridgeActivity {

    private static final String JS_WIDGET_BRIDGE =
        "(function(){" +
        "if(typeof window.HabiticoNativeWidget==='undefined')return;" +
        "function pushSyncConfig(){" +
        "  try{" +
        "    var cfg=null;" +
        "    if(typeof window.__habiticoGetFbSyncConfig==='function'){" +
        "      cfg=window.__habiticoGetFbSyncConfig();" +
        "    }else{" +
        "      var raw=localStorage.getItem('__habitico_fb_cfg');" +
        "      if(raw)cfg=JSON.parse(raw);" +
        "    }" +
        "    if(cfg&&typeof window.HabiticoNativeWidget.saveSyncConfig==='function'){" +
        "      window.HabiticoNativeWidget.saveSyncConfig(cfg.url||'',cfg.secret||'',cfg.deviceId||'');" +
        "    }" +
        "  }catch(e){}" +
        "}" +
        "function addDaysYMD(ymd,delta){" +
        "  try{" +
        "    var parts=String(ymd||'').split('-');" +
        "    var d=new Date(Number(parts[0]),Number(parts[1])-1,Number(parts[2]));" +
        "    d.setDate(d.getDate()+delta);" +
        "    var pad=function(n){return String(n).padStart(2,'0');};" +
        "    return d.getFullYear()+'-'+pad(d.getMonth()+1)+'-'+pad(d.getDate());" +
        "  }catch(e){return ymd;}" +
        "}" +
        "function buildPayload(){" +
        "  try{" +
        "    if(typeof ensureTimeBlockingState==='function')ensureTimeBlockingState();" +
        "    if(typeof tbSortBlocksChronologically==='function')tbSortBlocksChronologically();" +
        "    var today=(typeof getSystemTodayYMD==='function')?getSystemTodayYMD():new Date().toISOString().slice(0,10);" +
        "    var tomorrow=addDaysYMD(today,1);" +
        "    var blocks=(typeof state!=='undefined'&&state&&state.timeBlocking&&Array.isArray(state.timeBlocking.blocks))?state.timeBlocking.blocks:[];" +
        "    var themeIcons={fajr:'🌅',dhuhr:'☀️',asr:'🌿',maghrib:'🌇',isha:'🌌',rose:'🌸'};" +
        "    function buildForDate(dateStr){" +
        "      return blocks.map(function(b){" +
        "        var rawTasks=(typeof getTbTasksForBlock==='function')?getTbTasksForBlock(dateStr,b.id):[];" +
        "        var tasks=rawTasks.map(function(t){return{" +
        "          id:t.id||''," +
        "          isFixedQuota:!!t.isFixedQuota," +
        "          ruleId:t.ruleId||''," +
        "          quotaTitle:t.quotaTitle||''," +
        "          title:t.title||''," +
        "          priority:t.priority==='nice'?'nice':'main'," +
        "          reminder:!!t.reminder," +
        "          reminderTime:t.reminderTime||b.startTime||''," +
        "          estMin:Number(t.estMin)||0," +
        "          done:!!t.done" +
        "        };});" +
        "        return{" +
        "          id:b.id||''," +
        "          name:b.name||''," +
        "          theme:b.theme||'fajr'," +
        "          icon:themeIcons[b.theme]||'⏱️'," +
        "          startTime:b.startTime||'00:00'," +
        "          endTime:b.endTime||'00:00'," +
        "          tasks:tasks" +
        "        };" +
        "      });" +
        "    }" +
        "    var todayBlocks=buildForDate(today);" +
        "    var tomorrowBlocks=buildForDate(tomorrow);" +
        "    var days={};days[today]=todayBlocks;days[tomorrow]=tomorrowBlocks;" +
        "    return JSON.stringify({date:today,tomorrowDate:tomorrow,updatedAt:Date.now(),blocks:todayBlocks,days:days});" +
        "  }catch(e){return null;}" +
        "}" +
        "function pushToWidget(){" +
        "  var p=buildPayload();" +
        "  if(p){try{window.HabiticoNativeWidget.pushTimeBlockingPayload(p);}catch(e){}}" +
        "}" +
        "function drainWidgetActions(){" +
        "  try{" +
        "    var raw=window.HabiticoNativeWidget.consumePendingActions();" +
        "    var acts=raw?JSON.parse(raw):[];" +
        "    if(!Array.isArray(acts)||!acts.length)return false;" +
        "    if(typeof ensureTimeBlockingState==='function')ensureTimeBlockingState();" +
        "    var changed=false;" +
        "    acts.forEach(function(a){" +
        "      if(!a||!a.dateStr)return;" +
        "      if(a.type==='fixed_quota'&&a.ruleId&&typeof toggleTbFixedQuotaDone==='function'){" +
        "        var ov=((state.timeBlocking.fixedQuotaOverrides||{})[a.dateStr]||{})[a.ruleId]||{};" +
        "        if(!!ov.done!==!!a.done){toggleTbFixedQuotaDone(a.dateStr,a.ruleId);changed=true;}" +
        "      }else if(a.type==='task'&&a.blockId&&a.taskId&&typeof toggleTbTaskDone==='function'){" +
        "        var arr=((state.timeBlocking.daysTasks||{})[a.dateStr]||{})[a.blockId]||[];" +
        "        var t=arr.find(function(x){return x&&x.id===a.taskId;});" +
        "        if(t&&!!t.done!==!!a.done){toggleTbTaskDone(a.dateStr,a.blockId,a.taskId);changed=true;}" +
        "      }" +
        "    });" +
        "    if(changed){" +
        "      if(typeof saveState==='function')saveState();" +
        "      if(typeof renderAll==='function')renderAll();" +
        "    }" +
        "    return changed;" +
        "  }catch(e){return false;}" +
        "}" +
        "function checkOpenTab(){" +
        "  try{" +
        "    var tab=window.HabiticoNativeWidget.consumeOpenTab();" +
        "    if(tab==='tabTimeBlocking'&&typeof switchTab==='function'){" +
        "      switchTab('tabTimeBlocking');" +
        "    }" +
        "  }catch(e){}" +
        "}" +
        "window.__habiticoPushWidgetOnly=function(){" +
        "  pushSyncConfig();" +
        "  pushToWidget();" +
        "};" +
        "window.__habiticoWidgetSyncNow=function(){" +
        "  if(typeof state==='undefined'||!state)return;" +
        "  pushSyncConfig();" +
        "  drainWidgetActions();" +
        "  checkOpenTab();" +
        "  pushToWidget();" +
        "};" +
        "if(!window.__habiticoWidgetBridgeInstalled){" +
        "  window.__habiticoWidgetBridgeInstalled=true;" +
        "  var _debT=null;" +
        "  function schedulePush(){clearTimeout(_debT);_debT=setTimeout(pushToWidget,350);}" +
        "  if(typeof window.saveState==='function'){" +
        "    var _origSave=window.saveState;" +
        "    window.saveState=function(){var r=_origSave.apply(this,arguments);schedulePush();return r;};" +
        "  }" +
        "  document.addEventListener('visibilitychange',function(){if(!document.hidden)window.__habiticoWidgetSyncNow();});" +
        "  setInterval(pushToWidget,30000);" +
        "}" +
        "setTimeout(window.__habiticoWidgetSyncNow,450);" +
        "})();";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        handleLaunchIntent(getIntent());

        if (this.bridge != null && this.bridge.getWebView() != null) {
            WebView wv = this.bridge.getWebView();
            wv.addJavascriptInterface(new WidgetJsInterface(), "HabiticoNativeWidget");
            this.bridge.addWebViewListener(new WebViewListener() {
                @Override
                public void onPageLoaded(WebView webView) {
                    injectWidgetBridge(webView);
                }
            });
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
        if (this.bridge != null && this.bridge.getWebView() != null) {
            injectWidgetBridge(this.bridge.getWebView());
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (this.bridge != null && this.bridge.getWebView() != null) {
            injectWidgetBridge(this.bridge.getWebView());
        }
    }

    private void handleLaunchIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra("open_time_blocking", false)) {
            HabiticoWidgetStore.setOpenTab(this, "tabTimeBlocking");
        }
    }

    private void injectWidgetBridge(WebView webView) {
        if (webView == null) return;
        webView.post(() -> webView.evaluateJavascript(JS_WIDGET_BRIDGE, null));
    }

    private class WidgetJsInterface {
        @JavascriptInterface
        public void saveSyncConfig(String url, String secret, String deviceId) {
            HabiticoWidgetStore.saveSyncConfig(MainActivity.this, url, secret, deviceId);
        }

        @JavascriptInterface
        public void pushTimeBlockingPayload(String jsonStr) {
            HabiticoWidgetStore.saveSnapshot(MainActivity.this, jsonStr);
            TimeBlockWidgetProvider.updateAllWidgets(MainActivity.this);
            TimeBlockWidgetProvider.scheduleNextTick(MainActivity.this);
        }

        @JavascriptInterface
        public String consumePendingActions() {
            return HabiticoWidgetStore.consumePendingActionsJson(MainActivity.this);
        }

        @JavascriptInterface
        public String consumeOpenTab() {
            return HabiticoWidgetStore.consumeOpenTab(MainActivity.this);
        }
    }
}
