package speed.dot;
final class Average {
 long first=-1,last;
 double sum,prev;
 boolean lost;
 void add(long t,double v){
  if(first<0){first=last=t;prev=v;return;}
  if(t<=last||t>first+30000)return;
  if(t-last>4000)lost=true;
  sum+=(t-last)*(v+prev)/2;
  last=t;prev=v;
 }
 double result(){
  if(first<0||lost||last-first<27000)return Double.NaN;
  return 3.6*(sum+prev*(first+30000-last))/30000;
 }
}