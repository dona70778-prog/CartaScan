package it.cartascan.app;

import java.util.List;
import static it.cartascan.app.MeasureGeometry.Point;
public final class PhotoMeasureFixture {
    public static void main(String[] args) {
        Point refA=new Point(50,50),refB=new Point(100,50);
        double scale=MeasureGeometry.cmPerPixel(10,refA,refB);
        expect(0.2,scale);
        expect(5,MeasureGeometry.distance(new Point(100,100),new Point(115,120))*scale);
        Point p=new Point(50,70),q=new Point(100,70),r=new Point(100,90),s=new Point(50,90);
        expect(40,MeasureGeometry.area(List.of(p,q,r,s))*scale*scale);
        expect(40,MeasureGeometry.area(List.of(p,s,r,q))*scale*scale);
        invalid(MeasureGeometry.area(List.of(p,r,q,s)));
        invalid(MeasureGeometry.area(List.of(p,q,q,s)));
        invalid(MeasureGeometry.area(List.of(p,new Point(75,70),q)));
        invalid(MeasureGeometry.area(List.of(p,q,new Point(75,70),r,s)));
        invalid(MeasureGeometry.cmPerPixel(10,p,new Point(51,70)));
        invalid(MeasureGeometry.cmPerPixel(-1,refA,refB));
        invalid(MeasureGeometry.distance(new Point(Double.NaN,90),p));
        System.out.println("PhotoMeasureFixture: 10 verifiche geometriche OK.");
    }
    private static void expect(double n,double v){if(!Double.isFinite(v)||Math.abs(v-n)>1e-8)throw new AssertionError(v+" != "+n);}
    private static void invalid(double v){if(!Double.isNaN(v))throw new AssertionError("Expected NaN, got "+v);}
}
