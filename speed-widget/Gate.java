package speed.dot;
import android.app.*;
import android.content.*;
import android.location.*;
import android.os.*;
import android.provider.Settings;
import android.widget.Toast;
public class Gate extends Activity {
 public static class Setup extends Activity {
  protected void onCreate(Bundle b){
   super.onCreate(b);
   android.widget.LinearLayout col=new android.widget.LinearLayout(this);
   col.setOrientation(1);col.setGravity(17);col.setBackgroundColor(0xff090a10);
   int pad=(int)(24*getResources().getDisplayMetrics().density);
   col.setPadding(pad,pad,pad,pad);
   android.view.View preview=getLayoutInflater().inflate(R.layout.speed,col,false);
   col.addView(preview,8*pad,4*pad);
   android.widget.TextView info=new android.widget.TextView(this);
   info.setText("Speed Dot Clock\nTap the clock on your home screen for a 30-second speed check.");
   info.setTextSize(17);info.setGravity(17);info.setPadding(0,pad,0,pad);col.addView(info);
   android.widget.Button add=new android.widget.Button(this);add.setText("Add widget");
   col.addView(add);setContentView(col);
   add.setOnClickListener(new android.view.View.OnClickListener(){
    public void onClick(android.view.View v){
     android.appwidget.AppWidgetManager m=android.appwidget.AppWidgetManager.getInstance(Setup.this);
     ComponentName name=new ComponentName(Setup.this,Meter.class);
     try{
      if(m.isRequestPinAppWidgetSupported()&&m.requestPinAppWidget(name,null,null))return;
     }catch(RuntimeException ignored){}
     info.setText("Long-press an empty space on your home screen, choose Widgets, then drag Speed Dot Clock onto the screen.");
    }
   });
  }
 }
 boolean busy;
 protected void onResume(){
  super.onResume();
  if(busy)return;
  busy=true;
  if(checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=0){
   requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,android.Manifest.permission.ACCESS_COARSE_LOCATION},1);return;
  }
  if(!getSystemService(LocationManager.class).isProviderEnabled("gps")){
   Toast.makeText(this,"Turn on Location, then come back",Toast.LENGTH_LONG).show();
   startActivityForResult(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),2);return;
  }
  try{startForegroundService(new Intent(this,Sample.class));}
  catch(RuntimeException e){Meter.clock(this);Toast.makeText(this,"Tap again to retry GPS",Toast.LENGTH_SHORT).show();}
  finish();
 }
 public void onRequestPermissionsResult(int code,String[] names,int[] values){
  super.onRequestPermissionsResult(code,names,values);
  if(checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=0){
   Toast.makeText(this,"Enable precise location for Speed Dot in app permissions",Toast.LENGTH_LONG).show();
   finish();
  }else busy=false;
 }
 protected void onActivityResult(int code,int result,Intent data){
  super.onActivityResult(code,result,data);
  if(!getSystemService(LocationManager.class).isProviderEnabled("gps"))finish();
  else busy=false;
 }
}