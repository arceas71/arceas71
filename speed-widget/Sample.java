package speed.dot;
import android.app.*;
import android.content.*;
import android.location.*;
import android.os.*;
import java.util.Locale;
import java.text.SimpleDateFormat;
import java.util.Date;
public class Sample extends Service implements LocationListener,Runnable {
 final Handler h=new Handler(Looper.getMainLooper());
 final Average avg=new Average();
 LocationManager gps;
 long start;
 boolean done;
 public IBinder onBind(Intent i){return null;}
 public int onStartCommand(Intent i,int flags,int id){
  if(gps!=null)return START_NOT_STICKY;
  getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel("speed","GPS speed",NotificationManager.IMPORTANCE_LOW));
  try{
   startForeground(1,new Notification.Builder(this,"speed").setSmallIcon(R.drawable.speed).setContentTitle("Measuring speed").setContentText("30 seconds after GPS lock").build());
   start=SystemClock.elapsedRealtime();
   gps=getSystemService(LocationManager.class);
   gps.requestLocationUpdates("gps",500,0,this);run();
  }catch(RuntimeException e){end(false);}
  return START_NOT_STICKY;
 }
 public void onLocationChanged(Location l){
  long t=l.getElapsedRealtimeNanos()/1000000;
  if(done||t<start||SystemClock.elapsedRealtime()-t>2000||!l.hasSpeed()||!Float.isFinite(l.getSpeed())||l.getSpeed()<0||(l.hasSpeedAccuracy()&&l.getSpeedAccuracyMetersPerSecond()>3))return;
  boolean first=avg.first<0;
  avg.add(t,l.getSpeed());
  if(first){h.removeCallbacks(this);run();}
 }
 public void run(){
  if(done)return;
  long now=SystemClock.elapsedRealtime();
  long left=avg.first<0?start+45000-now:avg.first+30000-now;
  if(left<=0){end(avg.first>=0);return;}
  Meter.show(this,avg.first<0?"--":String.valueOf((left+999)/1000),avg.first<0?"FINDING GPS":"SEC LEFT");
  h.postDelayed(this,Math.min(1000,left));
 }
 void end(boolean ok){
  if(done)return;
  done=true;
  double value=avg.result();
  if(ok&&Double.isFinite(value)){
   String s=String.format(Locale.US,"%.1f",value);
   String label="AVG "+new SimpleDateFormat("HH:mm",Locale.US).format(new Date());
   getSharedPreferences("speed",0).edit().putString("avg",s).putString("label",label).apply();
   Meter.show(this,s,label);
  }else Meter.show(this,"--","GPS LOST / RETRY");
  stopSelf();
 }
 public void onProviderDisabled(String s){end(false);}
 public void onProviderEnabled(String s){}
 public void onStatusChanged(String s,int i,Bundle b){}
 public void onDestroy(){
  h.removeCallbacksAndMessages(null);
  if(gps!=null)gps.removeUpdates(this);
  super.onDestroy();
 }
}