package speed.dot;
import android.app.*;
import android.appwidget.*;
import android.content.*;
import android.graphics.*;
import android.widget.*;
public class Meter extends AppWidgetProvider {
 static final String[] font={"0e11131519110e","040c040404040e","0e11010204081f","1e01010e01011e","02060a121f0202","1f10101e01011e","0e10101e11110e","1f010204080808","0e11110e11110e","0e11110f01010e","0000001f000000","00000000000001"};
 public void onUpdate(Context c,AppWidgetManager m,int[] ids){
  SharedPreferences p=c.getSharedPreferences("speed",0);
  show(c,p.getString("avg","--"),p.getString("label","TAP  /  30 S"));
 }
 static void show(Context c,String s,String label){
  Bitmap b=Bitmap.createBitmap(720,300,Bitmap.Config.ARGB_8888);
  Canvas a=new Canvas(b);Paint p=new Paint(3);
  p.setColor(Color.WHITE);a.drawRoundRect(0,0,720,300,48,48,p);
  p.setColor(0xff121212);
  int width=-1;
  for(char ch:s.toCharArray())width+=ch=='.'?2:6;
  float d=Math.min(28f,640f/width),x=360-(width-1)*d/2;
  for(char ch:s.toCharArray()){
   String glyph=font["0123456789-.".indexOf(ch)];
   int n=ch=='.'?1:5;
   for(int i=0;i<7;i++){
    int bits=Integer.parseInt(glyph.substring(i*2,i*2+2),16);
    for(int j=0;j<n;j++)if((bits&(1<<(n-1-j)))!=0)a.drawCircle(x+j*d,126+(i-3)*d,d*.406f,p);
   }
   x+=(n+1)*d;
  }
  p.setTypeface(Typeface.MONOSPACE);p.setTextSize(31);p.setTextAlign(Paint.Align.CENTER);
  String caption=label.startsWith("AVG")?label+"   KM/H":label;
  a.drawText(caption,370,268,p);
  p.setColor(0xffed302e);a.drawCircle(345-p.measureText(caption)/2,257,9,p);
  RemoteViews rv=new RemoteViews(c.getPackageName(),R.layout.speed);
  rv.setImageViewBitmap(R.id.reading,b);rv.setContentDescription(R.id.reading,s+" "+label+" km/h. Tap to measure");
  rv.setOnClickPendingIntent(R.id.reading,PendingIntent.getActivity(c,0,new Intent(c,Gate.class),PendingIntent.FLAG_IMMUTABLE));
  AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c,Meter.class),rv);
 }
}