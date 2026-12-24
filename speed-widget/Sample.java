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
 int quality;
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
  quality=!l.hasSpeedAccuracy()?0xffbbbbbb:l.getSpeedAccuracyMetersPerSecond()<=1?0xff40db96:0xffffbc42;
  if(first){h.removeCallbacks(this);run();}
 }
 public void run(){
  if(done)return;
  long now=SystemClock.elapsedRealtime();
  long left=avg.first<0?start+45000-now:avg.first+30000-now;
  if(left<=0){end(avg.first>=0);return;}
  if(avg.first<0)Meter.render(this,null,"FINDING GPS",0xffffbc42);
  else if(now-avg.last>4000){end(false);return;}
  else if(now-avg.last>2000)Meter.render(this,"--","WEAK GPS",0xffff5252);
  else Meter.render(this,String.format(Locale.US,"%.1f",avg.prev*3.6),"KM/H  "+((left+999)/1000)+" S",quality);
  h.postDelayed(this,Math.min(1000,left));
 }
 void end(boolean ok){
  if(done)return;
  done=true;
  h.removeCallbacks(this);
  if(gps!=null)gps.removeUpdates(this);
  double value=avg.result();
  boolean valid=ok&&Double.isFinite(value);
  if(valid)Meter.render(this,String.format(Locale.US,"%.1f",value),"AVG 30 S  KM/H",0);
  else Meter.render(this,null,"GPS LOST",0xffff5252);
  h.postDelayed(new Runnable(){public void run(){Meter.clock(Sample.this);stopSelf();}},valid?10000:4000);
 }
 public void onProviderDisabled(String s){end(false);}
 public void onProviderEnabled(String s){}
 public void onStatusChanged(String s,int i,Bundle b){}
 public void onDestroy(){
  h.removeCallbacksAndMessages(null);
  if(gps!=null)gps.removeUpdates(this);
  Meter.clock(this);
  super.onDestroy();
 }
}