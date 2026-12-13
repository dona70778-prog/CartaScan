package it.cartascan.app;

import java.util.List;

/** Uniformly scaled, two-dimensional image-plane geometry; no perspective inference. */
final class MeasureGeometry {
    static final class Point {
        final double x,y;
        Point(double x,double y){this.x=x;this.y=y;}
    }
    private MeasureGeometry(){}
    static double distance(Point a,Point b){return Math.hypot(b.x-a.x,b.y-a.y);}
    static double cmPerPixel(double centimeters,Point a,Point b){
        double baseline=distance(a,b);
        return Double.isFinite(centimeters)&&centimeters>0&&Double.isFinite(baseline)&&baseline>=4
            ? centimeters/baseline : Double.NaN;
    }
    static double area(List<Point> pts){
        int n=pts.size();
        if(n<3||n>32)return Double.NaN;
        for(int i=0;i<n;i++){
            Point p=pts.get(i),q=pts.get((i+1)%n);
            if(!Double.isFinite(p.x)||!Double.isFinite(p.y)||distance(p,q)<1)return Double.NaN;
            Point r=pts.get((i+n-1)%n);
            if(orientation(r,p,q)==0&&(r.x-p.x)*(q.x-p.x)+(r.y-p.y)*(q.y-p.y)>0)return Double.NaN;
        }
        // Reject accidental self-crossing or touching outlines, not just cancel their areas.
        for(int i=0;i<n;i++)for(int j=i+1;j<n;j++){
            if(j==i+1||i==0&&j==n-1)continue;
            Point a=pts.get(i),b=pts.get((i+1)%n),c=pts.get(j),d=pts.get((j+1)%n);
            if(intersects(a,b,c,d))return Double.NaN;
        }
        double twice=0;
        Point origin=pts.get(0);
        for(int i=1;i<n-1;i++)twice+=cross(origin,pts.get(i),pts.get(i+1));
        double result=Math.abs(twice)/2;
        return Double.isFinite(result)&&result>=1?result:Double.NaN;
    }
    private static double cross(Point a,Point b,Point c){
        return (b.x-a.x)*(c.y-a.y)-(b.y-a.y)*(c.x-a.x);
    }
    private static int orientation(Point a,Point b,Point c){
        double value=cross(a,b,c);
        return value>1e-8?1:value< -1e-8? -1:0;
    }
    private static boolean between(Point a,Point b,Point c){
        return c.x>=Math.min(a.x,b.x)-1e-8&&c.x<=Math.max(a.x,b.x)+1e-8
            &&c.y>=Math.min(a.y,b.y)-1e-8&&c.y<=Math.max(a.y,b.y)+1e-8;
    }
    private static boolean intersects(Point a,Point b,Point c,Point d){
        int abc=orientation(a,b,c),abd=orientation(a,b,d),cda=orientation(c,d,a),cdb=orientation(c,d,b);
        return abc*abd<0&&cda*cdb<0
            ||abc==0&&between(a,b,c)||abd==0&&between(a,b,d)
            ||cda==0&&between(c,d,a)||cdb==0&&between(c,d,b);
    }
}
