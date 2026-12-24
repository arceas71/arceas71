package speed.dot;
import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.widget.*;
public class Meter extends AppWidgetProvider {
 public void onUpdate(Context c,AppWidgetManager m,int[] ids){clock(c);}
 static void clock(Context c){render(c,null,null,0);}
 static void render(Context c,String speed,String label,int color){
  RemoteViews v=new RemoteViews(c.getPackageName(),R.layout.speed);
  v.setViewVisibility(R.id.date0,label==null?0:8);
  v.setViewVisibility(R.id.date1,label==null?8:0);
  v.setViewVisibility(R.id.time0,speed==null?0:8);
  v.setViewVisibility(R.id.time1,speed==null?8:0);
  v.setViewVisibility(R.id.signal,color==0?8:0);
  v.setTextColor(R.id.signal,color);
  v.setTextViewText(R.id.date1,label);
  v.setTextViewText(R.id.time1,speed);
  v.setOnClickPendingIntent(R.id.root,PendingIntent.getActivity(c,0,new Intent(c,Gate.class),PendingIntent.FLAG_IMMUTABLE));
  AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c,Meter.class),v);
 }
}