package dev.toka.train;
import java.io.*;
class Sweep{
 public static void main(String[] args)throws Exception{
 for(String type:new String[]{"LEFT25","RIGHT25","LEFT32","RIGHT32","UP","DOWN","UP1","DOWN1"}){
 var plan=new RailPlan(new Track.Pos(0,0,0),Track.Side.SOUTH);
 plan.add(RailPlan.Kind.STRAIGHT,24);
 if(type.startsWith("LEFT")||type.startsWith("RIGHT"))plan.add(RailPlan.Kind.valueOf(type.substring(0,type.length()-2)),Integer.parseInt(type.substring(type.length()-2)));
 else for(int i=0;i<8;i++){plan.add(RailPlan.Kind.valueOf(type.replace("1","")),1);plan.add(RailPlan.Kind.STRAIGHT,type.endsWith("1")?1:2);}
 plan.add(RailPlan.Kind.STRAIGHT,24);
 var path=new CarPath();
 var rails=plan.rails();
 for(var r:rails)path.add(new Line.Point(r.pos().x(),r.pos().y()+(Track.slope(r.shape())?.5:0),r.pos().z()));
 try(var f=new PrintWriter("output/"+type+".csv")){
 for(double d=7;d<path.distance(rails.size()-1)-7;d+=.0625){
 var p=path.atLength(d);var q=path.at(path.place(d));
 f.println(p.x()+","+p.y()+","+p.z()+","+p.dx()+","+p.dz()+","+p.modelPitch(false)+","+q.x()+","+q.y()+","+q.z());
 }
 }
 }
 }
}
