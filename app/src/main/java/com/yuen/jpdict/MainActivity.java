package com.yuen.jpdict;

import android.Manifest;
import android.app.*;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import android.widget.RemoteViews;

import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {

    private boolean pendingProjectionSetup=false;
    private TextView groqStatus;
    private Button groqKeyButton;
    private final Runnable groqKeyChanged = this::refreshGroqStatus;

    static final Map<String,String[]> WORDS = new LinkedHashMap<>();
    static {
        WORDS.put("守る", new String[]{"まもる","mamoru","vt","守护；遵守；保护"});
        WORDS.put("守り", new String[]{"まもり","mamori","n","守护；保护；防守"});
        WORDS.put("漏る", new String[]{"もる","moru","vi","漏出；渗漏；从缝隙滴下"});
        WORDS.put("漏れる", new String[]{"もれる","moreru","vi","漏；泄漏；遗漏"});
        WORDS.put("曇る", new String[]{"くもる","kumoru","vi","阴天；变模糊；起雾"});
        WORDS.put("見る", new String[]{"みる","miru","vt","看；观看；观察"});
    }

    @Override public void onCreate(Bundle b){
        AppTheme.prepare(this);
        super.onCreate(b);
        AppTheme.window(this, AppTheme.PAGE);
        resetCrashDiagnosticsOnUpgrade();
        LinearLayout root=base();
        TextView title=title("日语悬浮搜索");
        root.addView(title);

        TextView buildInfo=text("当前版本：" + BuildConfig.VERSION_NAME
                + "  ·  versionCode " + BuildConfig.VERSION_CODE);
        buildInfo.setTextSize(14);
        AppTheme.text(buildInfo, 0xff6f7780);
        root.addView(buildInfo);

        groqStatus=text("");
        groqStatus.setTextSize(14);
        root.addView(groqStatus);
        groqKeyButton=button("", v -> GroqKeyStore.showEditor(this, this::refreshGroqStatus));
        root.addView(groqKeyButton);
        refreshGroqStatus();

        String lastCrash=getSharedPreferences("crash_log",MODE_PRIVATE)
                .getString("last","");
        if(lastCrash!=null && !lastCrash.trim().isEmpty()){
            TextView crash=text("上次 Java 崩溃：\n"+lastCrash);
            crash.setTextSize(12);
            AppTheme.text(crash, 0xffb00020);
            crash.setTextIsSelectable(true);
            root.addView(crash);
        }

        String exitInfo=systemExitSummary();
        if(exitInfo!=null && !exitInfo.isEmpty()){
            TextView exit=text("系统上次退出记录：\n"+exitInfo);
            exit.setTextSize(12);
            AppTheme.text(exit, 0xff8a3a00);
            exit.setTextIsSelectable(true);
            root.addView(exit);
        }

        String lastAction=getSharedPreferences("crash_log",MODE_PRIVATE)
                .getString("last_action","");
        if(lastAction!=null && !lastAction.isEmpty()){
            TextView action=text("崩溃前最后动作：\n"+lastAction);
            action.setTextSize(12);
            AppTheme.text(action, 0xff5d2e8c);
            action.setTextIsSelectable(true);
            root.addView(action);
        }

        String handled=getSharedPreferences("crash_log",MODE_PRIVATE)
                .getString("last_handled","");
        if(handled!=null && !handled.isEmpty()){
            TextView hv=text("已捕获异常：\n"+handled);
            hv.setTextSize(12);
            AppTheme.text(hv, 0xff9c1b1b);
            hv.setTextIsSelectable(true);
            root.addView(hv);
        }
        root.addView(button("🟠 开启浮动取词（悬浮 + OCR）", v->enableFloatingBubble()));
        root.addView(button("⛔ 关闭桌面悬浮球", v->stopService(new Intent(this,FloatingService.class))));
        root.addView(button("🔍 打开悬浮搜索页", v->openFloatingSearch()));
        root.addView(button("📷 屏幕 OCR", v->startActivity(new Intent(this,OcrActivity.class))));
        TextView note=text("支持系统查词与欧路词典。\n"
                +"轻点浮动按钮：打开原生悬浮搜索。\n"
                    +"拖动浮动按钮：对准文字停留 250ms 后识别，高亮后松手查词；来回划过文字可选定范围，屏幕底部指针自动移到按钮下方。原地长按 700ms 打开方向摇杆：上方句子、右侧日语、下方中文，所选语言与主页共用并保存。\n"
                +"屏幕共享只请求“共享整个屏幕”。");
        root.addView(note);
        setContentView(root);
        if(Settings.canDrawOverlays(this)) startFloatingBubble();
    }

    void enableFloatingBubble(){
        if(Settings.canDrawOverlays(this)){
            startFloatingBubble();
            Toast.makeText(this,
                    ScreenCaptureService.READY
                            ? "浮动取词已开启：拖动停留取词，长按选择模式"
                            : "浮动取词已开启：拖动可移动，停留取词时申请屏幕 OCR 授权",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        pendingProjectionSetup=true;
        Intent i=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:"+getPackageName()));
        startActivity(i);
        Toast.makeText(this,"请允许“显示在其他应用上层”；返回后即可拖动浮标取词",Toast.LENGTH_LONG).show();
    }

    void startFloatingBubble(){
        Intent i=new Intent(this,FloatingService.class);
        if(Build.VERSION.SDK_INT>=26) startForegroundService(i); else startService(i);
    }

    void openFloatingSearch(){
        if(!Settings.canDrawOverlays(this)){
            pendingProjectionSetup=true;
            Intent p=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:"+getPackageName()));
            startActivity(p);
            Toast.makeText(this,"请先允许“显示在其他应用上层”",Toast.LENGTH_LONG).show();
            return;
        }

        Intent i=new Intent(this,FloatingService.class)
                .setAction(FloatingService.ACTION_SHOW_SEARCH);
        if(Build.VERSION.SDK_INT>=26) startForegroundService(i); else startService(i);
    }

    @Override protected void onResume(){
        super.onResume();
        refreshGroqStatus();
        if(Settings.canDrawOverlays(this)){
            startFloatingBubble();
            if(pendingProjectionSetup){
                pendingProjectionSetup=false;
                Toast.makeText(this,
                        "悬浮球已开启；拖动可移动按钮；点“屏幕 OCR”开启识别",
                        Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override protected void onStart(){
        super.onStart();
        GroqKeyStore.addChangeListener(groqKeyChanged);
    }

    @Override protected void onStop(){
        GroqKeyStore.removeChangeListener(groqKeyChanged);
        super.onStop();
    }

    private void refreshGroqStatus(){
        if(groqStatus==null || groqKeyButton==null) return;
        boolean configured=GroqKeyStore.hasKey(this);
        groqStatus.setText("Groq AI：" + (configured ? "Key 已全局配置" : "未配置"));
        AppTheme.text(groqStatus, configured ? AppTheme.GREEN : 0xffb00020);
        groqKeyButton.setText(configured ? "🤖 更换 Groq Key" : "🤖 配置 Groq Key");
    }

    void resetCrashDiagnosticsOnUpgrade(){
        SharedPreferences p=getSharedPreferences("crash_log",MODE_PRIVATE);
        int saved=p.getInt("diagnostic_build_code",-1);
        if(saved==BuildConfig.VERSION_CODE) return;

        p.edit()
                .remove("last")
                .remove("time")
                .remove("last_action")
                .remove("last_action_time")
                .remove("last_handled")
                .putInt("diagnostic_build_code",BuildConfig.VERSION_CODE)
                .putLong("diagnostic_build_start",System.currentTimeMillis())
                .commit();
    }

    String systemExitSummary(){
        if(Build.VERSION.SDK_INT<30) return "";

        try{
            ActivityManager am=(ActivityManager)getSystemService(ACTIVITY_SERVICE);
            java.util.List<android.app.ApplicationExitInfo> list=
                    am.getHistoricalProcessExitReasons(getPackageName(),0,5);

            if(list==null || list.isEmpty()) return "";

            long buildStart=getSharedPreferences("crash_log",MODE_PRIVATE)
                    .getLong("diagnostic_build_start",0L);

            android.app.ApplicationExitInfo e=null;
            for(android.app.ApplicationExitInfo candidate:list){
                if(candidate.getTimestamp()>=buildStart){
                    e=candidate;
                    break;
                }
            }

            if(e==null) return "";

            return "reason="+exitReasonName(e.getReason())
                    +" ("+e.getReason()+")"
                    +"\nstatus="+e.getStatus()
                    +"\nimportance="+e.getImportance()
                    +"\ndescription="+String.valueOf(e.getDescription())
                    +"\ntimestamp="+new java.util.Date(e.getTimestamp());
        }catch(Throwable t){
            return "读取退出原因失败："+t.getClass().getSimpleName()+": "+t.getMessage();
        }
    }

    String exitReasonName(int reason){
        if(Build.VERSION.SDK_INT<30) return String.valueOf(reason);
        switch(reason){
            case android.app.ApplicationExitInfo.REASON_CRASH: return "CRASH";
            case android.app.ApplicationExitInfo.REASON_CRASH_NATIVE: return "CRASH_NATIVE";
            case android.app.ApplicationExitInfo.REASON_ANR: return "ANR";
            case android.app.ApplicationExitInfo.REASON_LOW_MEMORY: return "LOW_MEMORY";
            case android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE: return "EXCESSIVE_RESOURCE_USAGE";
            case android.app.ApplicationExitInfo.REASON_USER_REQUESTED: return "USER_REQUESTED";
            case android.app.ApplicationExitInfo.REASON_SIGNALED: return "SIGNALED";
            case android.app.ApplicationExitInfo.REASON_OTHER: return "OTHER";
            default: return "REASON_"+reason;
        }
    }

    static LinearLayout base(){
        LinearLayout l=new LinearLayout(App.get());
        l.setOrientation(LinearLayout.VERTICAL);
        int p=dp(20);
        l.setPadding(p,p,p,p);
        AppTheme.background(l, 0xfff7f7f7);
        return l;
    }
    static TextView title(String s){ TextView v=text(s); v.setTextSize(28); v.setPadding(0,0,0,dp(18)); return v; }
    static TextView text(String s){ TextView v=new TextView(App.get()); v.setText(s); AppTheme.text(v, 0xff222222); v.setTextSize(17); v.setPadding(0,dp(8),0,dp(8)); return v; }
    static Button button(String s, View.OnClickListener l){ Button b=new Button(App.get()); AppTheme.button(b); b.setText(s); b.setAllCaps(false); b.setOnClickListener(l); return b; }
    static int dp(int v){ return Math.round(v*App.get().getResources().getDisplayMetrics().density); }

    public static class SearchActivity extends Activity {
        @Override public void onCreate(Bundle b){
            super.onCreate(b);
            route(getIntent());
        }

        @Override protected void onNewIntent(Intent i){
            super.onNewIntent(i);
            setIntent(i);
            route(i);
        }

        void route(Intent i){
            String q=readIncoming(i);
            String value=q==null?"":q.trim();
            if(Settings.canDrawOverlays(this)){
                // Desktop/widget search needs the same mask and Back host as
                // Intent lookup; a direct float Service request has no host.
                Intent host=new Intent(this,LookupLinkActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK |
                                Intent.FLAG_ACTIVITY_NO_ANIMATION);
                if(value.isEmpty()){
                    host.putExtra(FloatingService.EXTRA_HOST_SEARCH,true);
                }else{
                    host.putExtra(FloatingService.EXTRA_LOOKUP_QUERY,value)
                            .putExtra(FloatingService.EXTRA_RETURN_TO_SEARCH,false);
                }
                startActivity(host);
            }else if(!value.isEmpty()){
                startActivity(new Intent(this,QuickLookupActivity.class)
                        .putExtra("query",value));
            }else{
                startActivity(new Intent(this,MainActivity.class));
            }
            finish();
            overridePendingTransition(0,0);
        }

        String readIncoming(Intent i){
            if(i==null)return null;
            if(Intent.ACTION_PROCESS_TEXT.equals(i.getAction())){
                CharSequence p=i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
                return p==null?null:p.toString();
            }
            if(Intent.ACTION_SEND.equals(i.getAction())) return i.getStringExtra(Intent.EXTRA_TEXT);
            if(Intent.ACTION_SEARCH.equals(i.getAction())) return i.getStringExtra("query");
            return i.getStringExtra("query");
        }
    }

    public static class OcrActivity extends Activity {
        static final String ACTION_FINISHED="com.yuen.jpdict.OCR_PERMISSION_FINISHED";
        static final int REQ_CAPTURE=7001, REQ_NOTIFY=7002;
        static void launch(Context c){c.startActivity(new Intent(c,OcrActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION));}
        private boolean granted;
        @Override public void onCreate(Bundle b){ super.onCreate(b); if(b==null)ask(true); }
        void ask(boolean requestNotification){
            try{
                getSharedPreferences("crash_log",MODE_PRIVATE)
                        .edit().putString("last_action","OCR_PERMISSION_ASK").commit();

                if(requestNotification && Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){
                    requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},REQ_NOTIFY);
                    return;
                }

                MediaProjectionManager m=(MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
                Intent captureIntent;
                if(Build.VERSION.SDK_INT>=34){
                    MediaProjectionConfig config=MediaProjectionConfig.createConfigForDefaultDisplay();
                    captureIntent=m.createScreenCaptureIntent(config);
                }else{
                    captureIntent=m.createScreenCaptureIntent();
                }
                startActivityForResult(captureIntent,REQ_CAPTURE);
            }catch(Throwable t){
                String msg=t.getClass().getSimpleName()
                        +(t.getMessage()==null?"":" · "+t.getMessage());
                getSharedPreferences("crash_log",MODE_PRIVATE)
                        .edit().putString("last_handled","OcrActivity.ask\n"+msg).commit();
                Toast.makeText(this,"屏幕共享授权异常："+msg,Toast.LENGTH_LONG).show();
                finish();
            }
        }
        @Override public void onRequestPermissionsResult(int r,String[] p,int[] g){
            super.onRequestPermissionsResult(r,p,g);
            if(r==REQ_NOTIFY){
                ask(false);
            }
        }
        @Override protected void onActivityResult(int r,int c,Intent data){
            super.onActivityResult(r,c,data);
            if(r==REQ_CAPTURE && c==RESULT_OK && data!=null){
                granted=true;
                Intent s=new Intent(this,ScreenCaptureService.class).putExtra("code",c).putExtra("data",data);
                if(Build.VERSION.SDK_INT>=26) startForegroundService(s); else startService(s);
                Toast.makeText(this,"录屏 OCR 已启动",Toast.LENGTH_LONG).show();
            }
            finish();
        }
        @Override protected void onDestroy(){
            if(isFinishing() && !isChangingConfigurations()){getSharedPreferences("crash_log",MODE_PRIVATE).edit().remove("last_action").apply();sendBroadcast(new Intent(ACTION_FINISHED).setPackage(getPackageName()).putExtra("granted",granted));}
            super.onDestroy();
        }
    }

    public static class ScreenCaptureService extends Service {
        static final String CH="ocr_capture", ACT_OCR="ocr_now", ACT_STOP="ocr_stop";
        static final long PREVIEW_OPERATION_TIMEOUT_MS=22_000;
        static final String STALLED_ERROR="OCR 引擎未响应，重新授权无效；请稍候或在系统设置强行停止后重开";
        public static final String ACT_OCR_REGION="ocr_region";
        public static final String ACT_OCR_PREVIEW="ocr_preview";
        public static final String ACT_OCR_REFINE="ocr_refine", ACT_OCR_CANCEL="ocr_cancel";
        public static final String ACT_OCR_TAP="ocr_tap";
        public static final String ACTION_PREVIEW="com.yuen.jpdict.OCR_PREVIEW";
        public static final String ACTION_PREVIEW_FRAME="com.yuen.jpdict.OCR_PREVIEW_FRAME";
        public static final String ACTION_RESULT="com.yuen.jpdict.OCR_RESULT";
        public static final String ACTION_STOPPED="com.yuen.jpdict.OCR_STOPPED";
        public static final String ACTION_READY="com.yuen.jpdict.OCR_READY";
        public static volatile boolean READY=false, EVER=false;
        MediaProjection projection; ScreenCaptureFrames captureFrames; VirtualDisplay vd; int w,h,dpi;
        MultilingualOcrRecognizer ocrRecognizer;
        boolean previewInFlight;
        long previewSession, previewOperation, modelOperation;
        long previewWatchdogSession;
        Intent activeRequest;
        Intent pendingPreview;
        OcrPreviewFrame previewFrame;
        OcrLanguageSettings.Language previewLanguage;
        OcrPickupMode previewMode=OcrPickupMode.WORD;
        final Handler captureMain=new Handler(Looper.getMainLooper());
        final ExecutorService phraseQueries=Executors.newSingleThreadExecutor(r->new Thread(r,"jpdict-phrase"));
        static final Set<Long> RETIRED_PREVIEW_TASKS=new HashSet<>();
        final Runnable previewWatchdog=()->timeoutPreviewOperation(previewWatchdogSession);
        @Override public void onCreate(){
            super.onCreate();
            ocrRecognizer=createOcrRecognizer();
            ensureChannel();
        }
        MultilingualOcrRecognizer createOcrRecognizer(){
            MultilingualOcrRecognizer recognizer=new MultilingualOcrRecognizer();
            recognizer.initialize(this);
            return recognizer;
        }
        @Override public int onStartCommand(Intent in,int flags,int id){
            if(in==null)return START_NOT_STICKY;
            String a=in.getAction();
            if(ACT_STOP.equals(a)){ stopCapture(); stopSelf(); return START_NOT_STICKY; }
            if(ACT_OCR.equals(a)){ captureOnce(null); return START_STICKY; }
            if(ACT_OCR_REGION.equals(a)){ captureOnce(in); return START_STICKY; }
            if(ACT_OCR_PREVIEW.equals(a)){ captureOnce(in); return START_STICKY; }
            if(ACT_OCR_REFINE.equals(a)){
                if(captureAlive())refinePreview(in);else requireProjection(in);
                return START_NOT_STICKY;
            }
            if(ACT_OCR_TAP.equals(a)){
                if(captureAlive())captureOnce(in);else requireProjection(in);
                return START_NOT_STICKY;
            }
            if(ACT_OCR_CANCEL.equals(a)){
                long canceled=in.getLongExtra("session",-1);
                if(previewSession==canceled)previewSession=0;
                if(pendingPreview!=null && pendingPreview.getLongExtra("session",-1)==canceled)pendingPreview=null;
                if(previewFrame!=null && previewFrame.session==canceled){previewFrame.close();previewFrame=null;}
                return START_NOT_STICKY;
            }
            Intent data=(Intent)in.getParcelableExtra("data"); int code=in.getIntExtra("code",Activity.RESULT_CANCELED);
            if(data!=null){
                Notification n=notification("录屏 OCR 正在启动","准备屏幕捕获…");
                if(Build.VERSION.SDK_INT>=29) startForeground(42,n,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
                else startForeground(42,n);
                startProjection(code,data);
            }
            return START_STICKY;
        }
        void startProjection(int code,Intent data){
            stopCapture();
            try{
                MediaProjectionManager mm=(MediaProjectionManager)getSystemService(MEDIA_PROJECTION_SERVICE);
                final MediaProjection current=mm.getMediaProjection(code,data);
                if(current==null)throw new IllegalStateException("没有取得屏幕共享会话");
                projection=current;
                current.registerCallback(new MediaProjection.Callback(){
                    @Override public void onStop(){ if(projection==current){stopCapture(true);stopSelf();} }
                    @Override public void onCapturedContentResize(int width,int height){ if(projection==current)resizeCapture(width,height); }
                },captureMain);
                DisplayMetrics dm=getResources().getDisplayMetrics(); dpi=dm.densityDpi;
                if(Build.VERSION.SDK_INT>=30){
                    android.view.WindowMetrics m=((WindowManager)getSystemService(WINDOW_SERVICE)).getMaximumWindowMetrics();
                    w=m.getBounds().width(); h=m.getBounds().height();
                } else { w=dm.widthPixels; h=dm.heightPixels; }
                captureFrames=new ScreenCaptureFrames(w,h,captureMain);
                vd=current.createVirtualDisplay("jp-ocr",w,h,dpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,captureFrames.surface(),new VirtualDisplay.Callback(){@Override public void onStopped(){if(projection==current){stopCapture(true);stopSelf();}}},captureMain);
                if(vd==null)throw new IllegalStateException("屏幕捕获窗口创建失败");
                READY=EVER=true;
                NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
                nm.cancel(44);nm.notify(42,notification("录屏 OCR 已开启","拖动停留 250ms 取词；长按选择并保存识别语言"));
                sendBroadcast(new Intent(ACTION_READY).setPackage(getPackageName()));
            }catch(RuntimeException error){
                stopCapture();stopSelf();
                Toast.makeText(this,"屏幕共享授权已失效，请重新授权："+error.getMessage(),Toast.LENGTH_LONG).show();
            }
        }
        boolean captureAlive(){
            return READY && projection!=null && captureFrames!=null && vd!=null && vd.getDisplay()!=null && vd.getDisplay().isValid();
        }
        void requireProjection(Intent request){
            if(pendingPreview!=null)request=pendingPreview;
            READY=false;stopCapture();
            if(request!=null && (ACT_OCR_PREVIEW.equals(request.getAction()) || ACT_OCR_REFINE.equals(request.getAction()) || ACT_OCR_TAP.equals(request.getAction()))){
                sendBroadcast(new Intent(ACTION_PREVIEW).setPackage(getPackageName()).putExtra("session",request.getLongExtra("session",-1)).putExtra("permission_required",true));
            }else{
                OcrActivity.launch(this);
                Toast.makeText(this,EVER?"录屏授权已被占用，请重新授权":"请先授予录屏权限",Toast.LENGTH_LONG).show();
            }
        }
        void resizeCapture(int width,int height){
            if(vd==null || width<=0 || height<=0 || (width==w && height==h))return;
            ScreenCaptureFrames next=new ScreenCaptureFrames(width,height,captureMain);
            ScreenCaptureFrames old=captureFrames;
            try{vd.resize(width,height,dpi);vd.setSurface(next.surface());}
            catch(RuntimeException error){next.close();throw error;}
            captureFrames=next;w=width;h=height;
            if(old!=null)old.close();
        }
        @Override public void onConfigurationChanged(android.content.res.Configuration config){
            super.onConfigurationChanged(config);
            android.util.DisplayMetrics metrics=new android.util.DisplayMetrics();
            ((WindowManager)getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(metrics);
            resizeCapture(metrics.widthPixels,metrics.heightPixels);
        }
        Notification notification(String title,String body){
            PendingIntent o=PendingIntent.getService(this,1,new Intent(this,ScreenCaptureService.class).setAction(ACT_OCR),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            PendingIntent s=PendingIntent.getService(this,2,new Intent(this,ScreenCaptureService.class).setAction(ACT_STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder=Build.VERSION.SDK_INT>=26
                    ? new Notification.Builder(this,CH) : new Notification.Builder(this);
            return builder.setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle(title).setContentText(body).setOngoing(true)
                    .addAction(new Notification.Action.Builder(null,"识别当前屏幕",o).build())
                    .addAction(new Notification.Action.Builder(null,"停止",s).build()).build();
        }
        void ensureChannel(){
            if(Build.VERSION.SDK_INT>=26) ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(new NotificationChannel(CH,"屏幕 OCR",NotificationManager.IMPORTANCE_DEFAULT));
        }
        void captureOnce(Intent request){
            final Intent operationRequest=request==null?new Intent(ACT_OCR):new Intent(request);
            final boolean preview=ACT_OCR_PREVIEW.equals(operationRequest.getAction());
            final boolean region=ACT_OCR_REGION.equals(operationRequest.getAction());
            final boolean tap=ACT_OCR_TAP.equals(operationRequest.getAction());
            final boolean sessionBound=preview||tap;
            final long session=operationRequest.getLongExtra("session",0);
            final long operation=sessionBound?session:-android.os.SystemClock.elapsedRealtimeNanos();
            if(retiredPreviewTaskCount()>=2){
                reportOcrFailure(operationRequest,STALLED_ERROR);
                return;
            }
            if(previewInFlight || pendingPreview!=null){
                Intent displaced=pendingPreview;
                pendingPreview=operationRequest;
                if(displaced!=null && ACT_OCR_TAP.equals(displaced.getAction()))
                    reportOcrFailure(displaced,"取词会话已失效，请重新拖动");
                if(sessionBound)sendPreviewStatus(session,"queued");
                if(!sessionBound || session!=previewSession){previewSession=0;
                    if(previewFrame!=null){previewFrame.close();previewFrame=null;}}
                if(!previewInFlight)captureMain.post(this::runPendingPreview);
                return;
            }
            if(previewSession!=session){previewSession=0;
                if(previewFrame!=null){previewFrame.close();previewFrame=null;}}
            final Rect target=tap?(Rect)operationRequest.getParcelableExtra("target"):null;
            if(tap){
                if(target==null || target.isEmpty()){reportOcrFailure(operationRequest,"取词区域无效");return;}
                previewSession=session;
            }
            if(!captureAlive()||captureFrames.missingFrame()){requireProjection(operationRequest);return;}
            final int rx=region?operationRequest.getIntExtra("x",0):0;
            final int ry=region?operationRequest.getIntExtra("y",0):0;
            final int rw=region?operationRequest.getIntExtra("w",w):w;
            final int rh=region?operationRequest.getIntExtra("h",h):h;

            activeRequest=operationRequest;
            if(sessionBound){
                previewSession=session;
                previewMode=OcrPickupMode.fromValue(operationRequest.getStringExtra("pickup_mode"));
                previewLanguage=previewMode==OcrPickupMode.ENGLISH?OcrLanguageSettings.Language.ENGLISH
                        :previewMode==OcrPickupMode.JAPANESE?OcrLanguageSettings.Language.JAPANESE
                        :previewMode==OcrPickupMode.CHINESE?OcrLanguageSettings.Language.CHINESE
                        :previewMode==OcrPickupMode.SENTENCE?OcrLanguageSettings.Language.MIXED
                        :operationRequest.hasExtra("language")?OcrLanguageSettings.Language.fromStored(operationRequest.getStringExtra("language")):OcrLanguageSettings.get(this).language();
            }else previewSession=0;
            beginPreviewOperation(operation);
            captureMain.postDelayed(new Runnable(){
                int attempts;
                @Override public void run(){
                if(operation!=previewOperation || activeRequest==null || (sessionBound && session!=previewSession)){
                    finishPreviewOperation(operation);return;}
                if(!captureAlive()){finishPreviewOperation(operation);requireProjection(operationRequest);return;}
                final ScreenCaptureFrames source=captureFrames;
                Rect crop=region?new Rect(rx,ry,rx+rw,ry+rh):tap?new Rect(target):null;
                try{source.copyLatest(crop,(bitmap,error,retryable)->{
                    // Copy completion may arrive after cancellation, rotation or
                    // a renewed projection. Only the owning capture can publish.
                    if(operation!=previewOperation || activeRequest==null || (sessionBound && session!=previewSession)){
                        if(bitmap!=null)bitmap.recycle();
                        finishPreviewOperation(operation);return;
                    }
                    if(source!=captureFrames){
                        if(bitmap!=null)bitmap.recycle();
                        if(tap)sendRefined(session,null,"屏幕画面已变化，请重新取词");
                        else captureFailed(preview,region,session,operation,"屏幕画面已变化，请重新取词");return;
                    }
                    if(bitmap==null){
                        if(retryable && ++attempts<(tap?15:(source.hasFrame?25:15))){captureMain.postDelayed(this,80);return;}
                        if(error==null||!source.hasFrame){finishPreviewOperation(operation);requireProjection(operationRequest);return;}
                        if(tap){sendRefined(session,null,retryable?"屏幕帧暂时不可用，请稍后重试":"截图失败："+error.getMessage());return;}
                        captureFailed(preview,region,session,operation,retryable?"屏幕帧暂时不可用，请稍后重试":"截图失败："+error.getMessage());
                        return;
                    }
                    if(tap){
                        runSelection(bitmap,new Rect(0,0,bitmap.getWidth(),bitmap.getHeight()),
                                operationRequest.getFloatExtra("aim_x",0)-target.left,
                                operationRequest.getFloatExtra("aim_y",0)-target.top,
                                operationRequest.getFloatExtra("tolerance",0),session,null,null,"准星附近没有文字，请重新对准",target.left,target.top);
                    }else if(preview){
                        sendBroadcast(new Intent(ACTION_PREVIEW_FRAME).setPackage(getPackageName()).putExtra("session",session));
                        recognizePreview(bitmap,session);
                    }else recognize(bitmap,region,operation);
                });}catch(RuntimeException error){
                    if(tap)sendRefined(session,null,"截图失败："+error.getMessage());
                    else captureFailed(preview,region,session,operation,"截图失败："+error.getMessage());
                }
                }
            },sessionBound?100:280);
        }
        /** Selection read for the tap band (frame == null) and refinement. */
        void runSelection(Bitmap bitmap,Rect target,float x,float y,float tolerance,long session,
                MultilingualOcrRecognizer.Region seed,OcrPreviewFrame frame,String emptyError,int ox,int oy){
            if(ocrRecognizer==null){
                releaseSelectionFrame(bitmap,frame);
                sendRefined(session,null,"OCR 识别器尚未就绪");
                return;
            }
            modelOperation=session;
            final OcrPickupMode requestMode=previewMode;
            final OcrLanguageSettings.Language requestLanguage=previewLanguage;
            ocrRecognizer.recognizeSelection(bitmap,target,seed,x,y,tolerance,requestLanguage,
                    requestMode==OcrPickupMode.SENTENCE,new MultilingualOcrRecognizer.SelectionCallback(){
                        public void onSuccess(String text,MultilingualOcrRecognizer.Region phrase,Rect box){
                            try{
                                String cleaned=requestLanguage==OcrLanguageSettings.Language.ENGLISH?OcrPickupMode.ENGLISH.clean(text):requestMode.clean(text);
                                sendRefined(session,cleaned,cleaned.isEmpty()?emptyError:null,phrase,box==null?null:packBoxes(Collections.singletonList(box),ox,oy),ox,oy);
                            }finally{releaseSelectionFrame(bitmap,frame);}
                        }
                        public void onFailure(Exception failure){
                            String msg=failure==null||failure.getMessage()==null?"识别失败":failure.getMessage();
                            try{sendRefined(session,null,msg);}finally{releaseSelectionFrame(bitmap,frame);}
                        }
                    });
        }
        void releaseSelectionFrame(Bitmap bitmap,OcrPreviewFrame frame){
            if(frame!=null){frame.close();frame.release();}
            else bitmap.recycle();
        }
        void captureFailed(boolean preview,boolean region,long session,long operation,String error){
            if(preview)sendPreview(session,null,error);
            else{if(region)sendOcrResult(null,error);else Toast.makeText(this,error,Toast.LENGTH_LONG).show();
                finishPreviewOperation(operation);}
        }
        void reportOcrFailure(Intent request,String error){
            String action=request==null?ACT_OCR:request.getAction();
            if(ACT_OCR_PREVIEW.equals(action)||ACT_OCR_REFINE.equals(action)||ACT_OCR_TAP.equals(action)){
                Intent out=new Intent(ACTION_PREVIEW).setPackage(getPackageName())
                        .putExtra("session",request.getLongExtra("session",-1));
                if(ACT_OCR_REFINE.equals(action)||ACT_OCR_TAP.equals(action))out.putExtra("refined",true);
                sendBroadcast(out.putExtra("error",error));
            }else if(ACT_OCR_REGION.equals(action))sendOcrResult(null,error);
            else Toast.makeText(this,error,Toast.LENGTH_LONG).show();
        }
        void runPendingPreview(){
            if(previewInFlight || pendingPreview==null)return;
            Intent next=pendingPreview;pendingPreview=null;
            captureOnce(next);
        }
        void finishPreviewOperation(long session){
            synchronized(RETIRED_PREVIEW_TASKS){RETIRED_PREVIEW_TASKS.remove(session);}
            if(!previewInFlight || session!=previewOperation)return;
            captureMain.removeCallbacks(previewWatchdog);
            previewInFlight=false;previewOperation=0;
            if(modelOperation==session)modelOperation=0;
            activeRequest=null;
            if(pendingPreview!=null)captureMain.post(this::runPendingPreview);
        }
        void beginPreviewOperation(long session){
            previewInFlight=true;previewOperation=session;previewWatchdogSession=session;
            captureMain.removeCallbacks(previewWatchdog);
            captureMain.postDelayed(previewWatchdog,PREVIEW_OPERATION_TIMEOUT_MS);
            if(previewSession==session)sendPreviewStatus(session,"processing");
        }
        void sendPreviewStatus(long session,String status){
            sendBroadcast(new Intent(ACTION_PREVIEW).setPackage(getPackageName())
                    .putExtra("session",session).putExtra(status,true));
        }
        void timeoutPreviewOperation(long session){
            if(!previewInFlight || session!=previewOperation)return;
            Intent failed=activeRequest;
            activeRequest=null;
            captureMain.removeCallbacks(previewWatchdog);
            previewInFlight=false;previewOperation=0;
            boolean notify=failed!=null && ACT_OCR_PREVIEW.equals(failed.getAction())
                    && previewSession==failed.getLongExtra("session",-1);
            if(notify)previewSession=0;
            if(previewFrame!=null && previewFrame.session==session){previewFrame.close();previewFrame=null;}
            boolean submitted=modelOperation==session;
            modelOperation=0;
            if(submitted){
                synchronized(RETIRED_PREVIEW_TASKS){RETIRED_PREVIEW_TASKS.add(session);}
            }

            // ML Kit Tasks cannot be canceled. Keep the borrowed bitmap alive
            // for a late callback, but replace the model client so a lost
            // callback cannot hold every later floating OCR gesture forever.
            // This process-wide cap survives MediaProjection service recreation;
            // if the process dies, its uncancelable SDK tasks die with it.
            if(retiredPreviewTaskCount()>1){
                Intent recovery=pendingPreview;
                pendingPreview=null;
                reportOcrFailure(failed,STALLED_ERROR);
                if(recovery!=null)reportOcrFailure(recovery,STALLED_ERROR);
                READY=false;stopCapture();stopCaptureService();
                return;
            }
            if(submitted){
                MultilingualOcrRecognizer stalled=ocrRecognizer;
                ocrRecognizer=createOcrRecognizer();
                if(stalled!=null)stalled.close();
            }
            if(notify || failed!=null && !ACT_OCR_PREVIEW.equals(failed.getAction()))
                reportOcrFailure(failed,"OCR 响应超时，已重置识别器，请重试");
            if(pendingPreview!=null)captureMain.post(this::runPendingPreview);
        }
        static int retiredPreviewTaskCount(){synchronized(RETIRED_PREVIEW_TASKS){return RETIRED_PREVIEW_TASKS.size();}}
        void recognizePreview(Bitmap bitmap,long session){
            if(ocrRecognizer==null){bitmap.recycle();sendPreview(session,null,"OCR 识别器尚未就绪");return;}
            modelOperation=session;
            if(previewFrame!=null)previewFrame.close();
            OcrPreviewFrame frame=new OcrPreviewFrame(session,bitmap);previewFrame=frame;
            frame.borrow(session);
            // Keep the preview and its local refinement on the same selected model.
            final OcrPickupMode requestMode=previewMode;
            final OcrLanguageSettings.Language requestLanguage=previewLanguage;
            ocrRecognizer.recognizeRegions(bitmap,requestLanguage,requestMode==OcrPickupMode.SENTENCE,new MultilingualOcrRecognizer.RegionsCallback(){
                public void onSuccess(java.util.List<MultilingualOcrRecognizer.Region> regions){
                    if(requestLanguage==OcrLanguageSettings.Language.ENGLISH){
                        java.util.List<MultilingualOcrRecognizer.Region> cleaned=new java.util.ArrayList<>();
                        for(MultilingualOcrRecognizer.Region region:regions){
                            MultilingualOcrRecognizer.Region word=region.clean(OcrPickupMode.ENGLISH);
                            if(!word.text.isEmpty())cleaned.add(word);
                        }
                        regions=cleaned;
                    }
                    try{sendPreview(session,regions,null);}finally{frame.release();}
                }
                public void onFailure(Exception error){
                    // A missed full-screen detection can still succeed on the enlarged local crop.
                    try{
                        if(error.getCause() instanceof com.google.mlkit.common.MlKitException)sendPreview(session,null,error.getMessage());
                        else sendPreview(session,java.util.Collections.emptyList(),null);
                    }finally{frame.release();}
                }
            });
        }
        void refinePreview(Intent request){
            long session=request.getLongExtra("session",-1);
            android.graphics.Rect target=request.getParcelableExtra("target");
            if(previewInFlight || session!=previewSession || target==null || target.isEmpty()){
                sendBroadcast(new Intent(ACTION_PREVIEW).setPackage(getPackageName()).putExtra("session",session).putExtra("refined",true).putExtra("error","取词会话已失效，请重新拖动"));return;
            }
            OcrPreviewFrame frame=previewFrame;
            Bitmap bitmap=frame==null?null:frame.borrow(session);
            if(bitmap==null || ocrRecognizer==null){
                if(bitmap!=null)frame.release();
                sendRefined(session,null,"屏幕共享或截图已失效，请重新拖动取词");return;
            }
            activeRequest=new Intent(request);
            beginPreviewOperation(session);
            String seedText=request.getStringExtra("seed");
            MultilingualOcrRecognizer.Region seed=seedText==null?null:new MultilingualOcrRecognizer.Region(seedText,target);
            if(seed!=null){
                seed.quality=request.getFloatExtra("quality",0);seed.boundedRange=request.getBooleanExtra("bounded_range",false);
                int[] selectionBoxes=request.getIntArrayExtra("selection_boxes");
                if(selectionBoxes!=null && selectionBoxes.length%4==0 && selectionBoxes.length<=64*4)
                    for(int i=0;i<selectionBoxes.length;i+=4){
                        Rect bounds=new Rect(selectionBoxes[i],selectionBoxes[i+1],selectionBoxes[i+2],selectionBoxes[i+3]);
                        if(!bounds.isEmpty() && target.contains(bounds))seed.selectedBounds.add(bounds);
                    }
            }
            runSelection(bitmap,target,request.getFloatExtra("aim_x",0),request.getFloatExtra("aim_y",0),request.getFloatExtra("tolerance",0),session,seed,frame,"准星附近没有拉丁字母单词，请重新对准",0,0);
        }
        void sendRefined(long session,String text,String error){ sendRefined(session,text,error,null,null,0,0); }
        void sendRefined(long session,String text,String error,MultilingualOcrRecognizer.Region phrase,int[] box,int ox,int oy){
            finishPreviewOperation(session);
            if(session!=previewSession)return;
            if(error!=null || text==null || phrase==null || phrase.text.equals(text)){
                broadcastRefined(session,text,error,box);
                return;
            }
            try{
                phraseQueries.execute(()->{
                    int[][] mb={box};
                    String chosen=resolvePhrase(text,phrase,ox,oy,mb);
                    captureMain.post(()->{ if(session==previewSession) broadcastRefined(session,chosen,null,mb[0]); });
                });
            }catch(RejectedExecutionException full){
                broadcastRefined(session,text,error,box);
            }
        }
        void broadcastRefined(long session,String text,String error,int[] boxes){
            Intent out=new Intent(ACTION_PREVIEW).setPackage(getPackageName()).putExtra("session",session).putExtra("refined",true);
            if(text!=null)out.putExtra("text",text);if(error!=null)out.putExtra("error",error);
            if(boxes!=null)out.putExtra("boxes",boxes);
            sendBroadcast(out);
        }
        static int[] packBoxes(List<Rect> rs,int ox,int oy){
            if(rs==null||rs.isEmpty())return null;
            int[] b=new int[rs.size()*4];
            for(int i=0;i<rs.size();i++){Rect r=rs.get(i);b[i*4]=r.left+ox;b[i*4+1]=r.top+oy;b[i*4+2]=r.right+ox;b[i*4+3]=r.bottom+oy;}
            return b;
        }
        /** Longest verified candidate containing the picked word wins; else the word. */
        String resolvePhrase(String text,MultilingualOcrRecognizer.Region phrase,int ox,int oy,int[][] mb){
            String[] words=phrase.text.split(" ");
            if(words.length<2)return text;
            Map<String,int[]> spans=new LinkedHashMap<>();
            for(int len=words.length;len>=2;len--)
                for(int at=0;at<words.length;at++){
                    if(!words[at].equals(text))continue;
                    for(int start=Math.max(0,at-len+1);start<=at && start+len<=words.length;start++){
                        StringBuilder joined=new StringBuilder();
                        for(int i=start;i<start+len;i++){ if(joined.length()>0)joined.append(' '); joined.append(words[i]); }
                        if(spans.get(joined.toString())==null)spans.put(joined.toString(),new int[]{start,start+len});
                    }
                }
            if(spans.isEmpty())return text;
            try{
                DictionaryRepository repository=DictionaryRepository.get(this);
                repository.ensureLoaded(loadError->{});
                Set<String> matches=repository.matchTerms(new ArrayList<>(spans.keySet()));
                for(Map.Entry<String,int[]> e:spans.entrySet()) if(matches.contains(e.getKey())){
                    List<Rect> sb=phrase.selectedBounds; int[] sp=e.getValue();
                    if(!sb.isEmpty()) mb[0]=packBoxes(sb.size()==words.length?sb.subList(sp[0],sp[1]):sb,ox,oy);
                    return e.getKey();
                }
            }catch(Exception ignored){}
            return text;
        }
        void sendPreview(long session,java.util.List<MultilingualOcrRecognizer.Region> regions,String error){
            finishPreviewOperation(session);
            if(session!=previewSession)return;
            Intent out=new Intent(ACTION_PREVIEW).setPackage(getPackageName()).putExtra("session",session);
            if(regions!=null){
                int chars=0;for(MultilingualOcrRecognizer.Region region:regions)chars+=region.text.length();
                if(regions.size()>4096 || chars>65536){error="屏幕文字过多，请缩放页面后重试";}
                else{
                    String[] words=new String[regions.size()];int[] boxes=new int[regions.size()*4];float[] quality=new float[regions.size()];
                    int symbolCount=0;for(MultilingualOcrRecognizer.Region region:regions)symbolCount+=region.symbols.size();
                    // Bound optional glyph geometry well below Binder's transaction limit.
                    symbolCount=Math.min(symbolCount,8192);
                    int[] symbolOwners=new int[symbolCount],symbolOffsets=new int[symbolCount*2],symbolBoxes=new int[symbolCount*4];
                    int symbolIndex=0;
                    for(int i=0;i<regions.size();i++){
                        MultilingualOcrRecognizer.Region region=regions.get(i);words[i]=region.text;
                        quality[i]=region.quality;
                        boxes[i*4]=region.bounds.left;boxes[i*4+1]=region.bounds.top;boxes[i*4+2]=region.bounds.right;boxes[i*4+3]=region.bounds.bottom;
                        for(MultilingualOcrRecognizer.Symbol symbol:region.symbols){
                            if(symbolIndex>=symbolCount)break;
                            symbolOwners[symbolIndex]=i;symbolOffsets[symbolIndex*2]=symbol.start;symbolOffsets[symbolIndex*2+1]=symbol.end;
                            symbolBoxes[symbolIndex*4]=symbol.bounds.left;symbolBoxes[symbolIndex*4+1]=symbol.bounds.top;
                            symbolBoxes[symbolIndex*4+2]=symbol.bounds.right;symbolBoxes[symbolIndex*4+3]=symbol.bounds.bottom;symbolIndex++;
                        }
                    }
                    out.putExtra("words",words).putExtra("boxes",boxes).putExtra("quality",quality)
                            .putExtra("symbol_owners",symbolOwners).putExtra("symbol_offsets",symbolOffsets).putExtra("symbol_boxes",symbolBoxes);
                }
            }
            if(error!=null)out.putExtra("error",error);
            sendBroadcast(out);
        }

        void recognize(Bitmap bmp, boolean region,long operation){
            MultilingualOcrRecognizer recognizer=ocrRecognizer;
            if(recognizer==null){
                try{
                    if(region) sendOcrResult(null,"OCR 识别器尚未就绪");
                    else Toast.makeText(this,"OCR 识别器尚未就绪",Toast.LENGTH_LONG).show();
                } finally {
                    try{ bmp.recycle(); }catch(Exception ignored){}
                    finishPreviewOperation(operation);
                }
                return;
            }

            modelOperation=operation;
            try{recognizer.recognize(
                    bmp,
                    new MultilingualOcrRecognizer.Callback() {
                        @Override public void onSuccess(String q) {
                            try {
                                if(operation!=previewOperation || activeRequest==null)return;
                                if(region){
                                    sendOcrResult(q,null);
                                }else{
                                    Intent i=new Intent(ScreenCaptureService.this,SearchActivity.class)
                                            .putExtra("query",q)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP);
                                    try{ startActivity(i); }catch(Exception e){ postResult(q); }
                                }
                            } finally {
                                try{ bmp.recycle(); }catch(Exception ignored){}
                                finishPreviewOperation(operation);
                            }
                        }

                        @Override public void onFailure(Exception e) {
                            try {
                                if(operation!=previewOperation || activeRequest==null)return;
                                String message=e==null || e.getMessage()==null
                                        ? "没有识别到文字"
                                        : e.getMessage();
                                if(region) sendOcrResult(null,"OCR 失败："+message);
                                else Toast.makeText(ScreenCaptureService.this,
                                        "OCR 失败："+message,Toast.LENGTH_LONG).show();
                            } finally {
                                try{ bmp.recycle(); }catch(Exception ignored){}
                                finishPreviewOperation(operation);
                            }
                        }
                    });
            }catch(RuntimeException error){
                try{bmp.recycle();}catch(Exception ignored){}
                captureFailed(false,region,0,operation,"OCR 失败："+error.getMessage());
            }
        }

        void sendOcrResult(String text,String error){
            if(text!=null && error==null){
                Intent show=new Intent(this,FloatingService.class)
                        .setAction(FloatingService.ACTION_SHOW_LOOKUP_OVERLAY)
                        .putExtra(FloatingService.EXTRA_LOOKUP_QUERY,text)
                        .putExtra(FloatingService.EXTRA_RETURN_TO_SEARCH,false);
                try{
                    if(Build.VERSION.SDK_INT>=26) startForegroundService(show);
                    else startService(show);
                    return;
                }catch(Throwable ignored){}
            }

            Intent out=new Intent(ACTION_RESULT).setPackage(getPackageName());
            if(text!=null) out.putExtra("text",text);
            if(error!=null) out.putExtra("error",error);
            sendBroadcast(out);
        }
        void postResult(String q){
            Intent i=new Intent(this,SearchActivity.class).putExtra("query",q);
            PendingIntent p=PendingIntent.getActivity(this,3,i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder builder=Build.VERSION.SDK_INT>=26
                    ? new Notification.Builder(this,CH) : new Notification.Builder(this);
            Notification n=builder.setSmallIcon(android.R.drawable.ic_menu_search).setContentTitle("OCR 识别结果").setContentText(q).setContentIntent(p).setAutoCancel(true).build();
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(43,n);
        }
        void stopCapture(){stopCapture(false);}
        void stopCapture(boolean revoked){
            boolean wasReady=READY;previewSession=0;pendingPreview=null;activeRequest=null;
            if(previewFrame!=null){previewFrame.close();previewFrame=null;}
            VirtualDisplay v=vd;vd=null;ScreenCaptureFrames r=captureFrames;captureFrames=null;MediaProjection p=projection;projection=null;READY=false;
            if(wasReady){sendBroadcast(new Intent(ACTION_STOPPED).setPackage(getPackageName()).putExtra("revoked",revoked));if(revoked)postReauth();}
            if(v!=null)v.release();if(r!=null)r.close();if(p!=null)try{p.stop();}catch(Exception ignored){}
        }
        void postReauth(){
            PendingIntent p=PendingIntent.getActivity(this,4,new Intent(this,OcrActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CH):new Notification.Builder(this);
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(44,b.setSmallIcon(android.R.drawable.ic_menu_camera).setContentTitle("录屏授权已被占用").setContentText("点击重新授权").setOngoing(true).setAutoCancel(true).setContentIntent(p).build());
        }
        void stopCaptureService(){stopSelf();}
        @Override public void onDestroy(){
            captureMain.removeCallbacksAndMessages(null);
            phraseQueries.shutdownNow();
            if(previewInFlight && modelOperation==previewOperation){
                synchronized(RETIRED_PREVIEW_TASKS){RETIRED_PREVIEW_TASKS.add(previewOperation);}
            }
            MultilingualOcrRecognizer recognizer=ocrRecognizer;
            ocrRecognizer=null;
            if(recognizer!=null) recognizer.close();
            stopCapture();
            previewInFlight=false;previewOperation=0;previewWatchdogSession=0;
            super.onDestroy();
        }
        @Override public android.os.IBinder onBind(Intent i){ return null; }
    }

    public static class SearchWidgetProvider extends AppWidgetProvider {
        @Override public void onReceive(Context context, Intent intent) {
            super.onReceive(context, intent);
            if (AppTheme.BOUNDARY.equals(intent.getAction())) AppTheme.refresh();
        }
        @Override public void onUpdate(Context c,AppWidgetManager m,int[] ids){
            for(int id:ids){
                RemoteViews rv=new RemoteViews(c.getPackageName(),R.layout.widget_search);
                rv.setInt(R.id.widget_root,"setBackgroundColor",AppTheme.color(AppTheme.CARD));
                rv.setTextColor(R.id.widget_label,AppTheme.color(AppTheme.INK));
                rv.setInt(R.id.widget_icon,"setColorFilter",AppTheme.color(AppTheme.MUTED));
                PendingIntent p=PendingIntent.getActivity(c,10,new Intent(c,SearchActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
                rv.setOnClickPendingIntent(R.id.widget_root,p); m.updateAppWidget(id,rv);
            }
        }
    }

    public static final class App extends Application {
        static Context c;

        @Override public void onCreate(){
            super.onCreate();
            c=this;
            AppTheme.init(this);

            Thread.UncaughtExceptionHandler previous =
                    Thread.getDefaultUncaughtExceptionHandler();

            Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
                try {
                    StringBuilder out=new StringBuilder();
                    out.append(throwable.getClass().getName())
                            .append(": ")
                            .append(throwable.getMessage()==null?"":throwable.getMessage())
                            .append("\n");

                    StackTraceElement[] trace=throwable.getStackTrace();
                    int max=Math.min(trace.length,24);
                    for(int i=0;i<max;i++){
                        out.append("  at ").append(trace[i].toString()).append("\n");
                    }

                    getSharedPreferences("crash_log",MODE_PRIVATE)
                            .edit()
                            .putString("last",out.toString())
                            .putLong("time",System.currentTimeMillis())
                            .commit();
                }catch(Throwable ignored){}

                if(previous!=null) previous.uncaughtException(thread,throwable);
            });
        }

        static Context get(){
            if(c!=null)return c;
            throw new IllegalStateException("App context not initialized");
        }
    }
}
