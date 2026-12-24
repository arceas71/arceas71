package speed.dot;
class Test {
 public static void main(String[] a){
  Average x=new Average(),y=new Average(),z=new Average();
  for(int i=0;i<=30;i++){x.add(1000*i,i);y.add(1000*i,0);if(i<10||i>18)z.add(1000*i,10);}
  if(x.result()!=54||y.result()!=0||!Double.isNaN(z.result()))throw new AssertionError();
 }
}