package com.etherstories.escore.managers;

import java.util.List;
import java.util.HashSet;

/** X/Z polygon with inclusive boundary and exact integer orientation. */
public final class DistrictPolygon {
    public record Point(int x,int z) {}
    private DistrictPolygon(){}
    private static long cross(Point a,Point b,Point c){
        return ((long)b.x-a.x)*((long)c.z-a.z)-((long)b.z-a.z)*((long)c.x-a.x);
    }
    private static boolean on(Point a,Point b,Point p){
        return cross(a,b,p)==0&&p.x>=Math.min(a.x,b.x)&&p.x<=Math.max(a.x,b.x)
                &&p.z>=Math.min(a.z,b.z)&&p.z<=Math.max(a.z,b.z);
    }
    private static boolean intersects(Point a,Point b,Point c,Point d){
        long u=cross(a,b,c),v=cross(a,b,d),w=cross(c,d,a),t=cross(c,d,b);
        if(on(a,b,c)||on(a,b,d)||on(c,d,a)||on(c,d,b))return true;
        return Long.signum(u)*Long.signum(v)<0&&Long.signum(w)*Long.signum(t)<0;
    }
    public static long twiceArea(List<Point> p){
        long sum=0;
        for(int i=0;i<p.size();i++){
            Point a=p.get(i),b=p.get((i+1)%p.size());
            sum+=(long)a.x*b.z-(long)a.z*b.x;
        }
        return Math.abs(sum);
    }
    public static String validate(List<Point> p){
        if(p.size()<3||p.size()>128)return "顶点数量须为 3–128";
        for(Point a:p)if(Math.abs((long)a.x)>30000000||Math.abs((long)a.z)>30000000)return "坐标超出世界范围";
        if(new HashSet<>(p).size()!=p.size())return "存在重复顶点";
        for(int i=0;i<p.size();i++){
            Point a=p.get(i),b=p.get((i+1)%p.size()),c=p.get((i+2)%p.size());
            if(on(a,b,c)||on(b,c,a))return "相邻边重叠";
            for(int j=i+2;j<p.size();j++){
                if(i==0&&j==p.size()-1)continue;
                if(intersects(a,b,p.get(j),p.get((j+1)%p.size())))return "边界自相交";
            }
        }
        return twiceArea(p)==0?"选区面积为零":null;
    }
    public static boolean contains(List<Point> p,int x,int z){
        Point q=new Point(x,z);boolean inside=false;
        for(int i=0,j=p.size()-1;i<p.size();j=i++){
            Point a=p.get(j),b=p.get(i);
            if(on(a,b,q))return true;
            if((a.z>z)!=(b.z>z)){
                long c=cross(a,b,q);
                if((b.z>a.z&&c>0)||(b.z<a.z&&c<0))inside=!inside;
            }
        }
        return inside;
    }
}
