package speed.dot;
import android.app.*;
import android.content.*;
import android.location.*;
import android.os.*;
import android.provider.Settings;
import android.widget.Toast;
public class Gate extends Activity {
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