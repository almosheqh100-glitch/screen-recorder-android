package com.example.screenrecorder;
import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.net.Uri;
import android.os.*;
import android.provider.*;
import android.util.DisplayMetrics;
import android.view.*;
import android.widget.Button;
import java.text.SimpleDateFormat;
import java.util.*;

public class ScreenRecordService extends Service {
 public static volatile boolean recording=false, starting=false;
 public static volatile String message="جاهز للتسجيل";
 static final String ACTION_PAUSE="PAUSE", ACTION_RESUME="RESUME";
 static final String PAUSE_LABEL="إيقاف مؤقت", RESUME_LABEL="استكمال";
 private static final int NOTIFICATION_ID=42;
 static volatile boolean paused=false;
 private MediaProjection projection;
 private MediaRecorder recorder;
 private VirtualDisplay display;
 private java.io.File outputFile;
 private boolean started, cleaning;
 private WindowManager windows;
 private Button overlay;
 private String filename;
 public void onCreate(){super.onCreate(); getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("recording","تسجيل الشاشة",NotificationManager.IMPORTANCE_LOW));}
 public int onStartCommand(Intent intent,int flags,int id){
  if(intent==null || "STOP".equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
  String action=intent.getAction();
  if(ACTION_PAUSE.equals(action) || ACTION_RESUME.equals(action)){
   setPaused(ACTION_PAUSE.equals(action));
   if(!started)stopSelf(id);
   return START_NOT_STICKY;
  }
  if(projection!=null || recording)return START_NOT_STICKY;
  try {
   boolean mic=intent.getBooleanExtra("mic",false);
   int type=ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
   if(mic && Build.VERSION.SDK_INT>=30)type|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
   startForeground(NOTIFICATION_ID,buildNotification(),type);
   Intent data=intent.getParcelableExtra("data");
   if(data==null)throw new IllegalArgumentException("إذن الشاشة مفقود");
   projection=getSystemService(MediaProjectionManager.class).getMediaProjection(intent.getIntExtra("resultCode",Activity.RESULT_CANCELED),data);
   projection.registerCallback(new MediaProjection.Callback(){public void onStop(){stopSelf();}},new Handler(getMainLooper()));
   DisplayMetrics metrics=new DisplayMetrics(); windows=getSystemService(WindowManager.class); windows.getDefaultDisplay().getRealMetrics(metrics);
   double scale=Math.min(1.0,1080.0/Math.min(metrics.widthPixels,metrics.heightPixels));
   int width=((int)(metrics.widthPixels*scale)/2)*2, height=((int)(metrics.heightPixels*scale)/2)*2;
   filename="record_"+new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date())+".mp4";
   java.io.File base=getExternalFilesDir(Environment.DIRECTORY_MOVIES);
   if(base==null)throw new IllegalStateException("تعذر الوصول إلى مساحة التطبيق");
   java.io.File directory=new java.io.File(base,"ScreenRecords");
   if(!directory.exists() && !directory.mkdirs())throw new IllegalStateException("تعذر إنشاء مجلد التسجيلات");
   outputFile=new java.io.File(directory,filename);
   recorder=new MediaRecorder();
   if(mic)recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
   recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE);recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
   recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264);if(mic)recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
   recorder.setVideoSize(width,height);recorder.setVideoEncodingBitRate(6000000);recorder.setVideoFrameRate(30);recorder.setOutputFile(outputFile.getAbsolutePath());recorder.prepare();
   display=projection.createVirtualDisplay("ScreenRecord",width,height,metrics.densityDpi,DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,recorder.getSurface(),null,null);
   recorder.start();started=true;recording=true;starting=false;message="جارٍ تسجيل الشاشة";
   updateNotification();
   showOverlay();
  }catch(Exception e){message="تعذر التسجيل: "+e.getMessage();starting=false;stopSelf();}
  return START_NOT_STICKY;
 }
 private PendingIntent recordingAction(int requestCode,String action){
  Intent intent=new Intent(this,ScreenRecordService.class).setAction(action);
  return PendingIntent.getService(this,requestCode,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
 }
 private Notification buildNotification(){
  PendingIntent open=PendingIntent.getActivity(this,2,new Intent(this,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  Notification.Builder notification=new Notification.Builder(this,"recording")
   .setSmallIcon(android.R.drawable.presence_video_online)
   .setContentTitle(paused ? "التسجيل متوقف مؤقتًا" : "جارٍ تسجيل الشاشة")
   .setContentText("اضغط إيقاف لإنهاء التسجيل").setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true);
  if(started){
   notification.addAction(new Notification.Action.Builder(
    paused ? android.R.drawable.ic_media_play : android.R.drawable.ic_media_pause,
    paused ? RESUME_LABEL : PAUSE_LABEL,paused ? recordingAction(4,ACTION_RESUME) : recordingAction(3,ACTION_PAUSE)).build());
  }
  return notification.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"إيقاف",recordingAction(1,"STOP")).build()).build();
 }
 private void updateNotification(){getSystemService(NotificationManager.class).notify(NOTIFICATION_ID,buildNotification());}
 private void setPaused(boolean pause){
  if(!started || cleaning || recorder==null || paused==pause)return;
  try{if(pause)recorder.pause();else recorder.resume();}
  catch(RuntimeException e){message=pause ? "تعذر إيقاف التسجيل مؤقتًا" : "تعذر استكمال التسجيل";return;}
  paused=pause;
  message=paused ? "التسجيل متوقف مؤقتًا" : "جارٍ تسجيل الشاشة";
  updateNotification();
 }
 private void showOverlay(){
  if(!Settings.canDrawOverlays(this))return;
  try{overlay=new Button(this);overlay.setText("إيقاف التسجيل");overlay.setOnClickListener(v -> stopSelf());
   WindowManager.LayoutParams params=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);params.gravity=Gravity.TOP|Gravity.END;params.x=16;params.y=100;windows.addView(overlay,params);
  }catch(RuntimeException ignored){overlay=null;}
 }
 public IBinder onBind(Intent intent){return null;}
 public void onDestroy(){
  if(!cleaning){cleaning=true;boolean valid=false;
   if(overlay!=null){try{windows.removeView(overlay);}catch(RuntimeException ignored){}overlay=null;}
   if(recorder!=null){try{if(started){recorder.stop();valid=true;}}catch(RuntimeException e){message="لم يُحفظ التسجيل؛ قد تكون مدته قصيرة جدًا.";}finally{try{recorder.release();}catch(RuntimeException ignored){}recorder=null;}}
   if(display!=null){display.release();display=null;}
   if(projection!=null){projection.stop();projection=null;}
   if(outputFile!=null){if(valid){message="تم حفظ الفيديو داخل التطبيق: "+filename;}else if(outputFile.exists())outputFile.delete();outputFile=null;}
   paused=false;recording=false;starting=false;stopForeground(STOP_FOREGROUND_REMOVE);
  }
  super.onDestroy();
 }
}
