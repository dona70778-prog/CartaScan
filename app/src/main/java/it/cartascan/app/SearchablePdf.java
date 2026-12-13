package it.cartascan.app;

import java.io.*;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Writes image pages plus a non-painted OCR layer. No PDF parsing or viewer scripting. */
final class SearchablePdf implements Closeable {
    private static final Charset LATIN=Charset.forName("windows-1252");
    private static final Pattern CONTROLS=Pattern.compile("[\\p{Cc}\\p{Cf}]");
    private static final char[] HEX="0123456789ABCDEF".toCharArray();
    private final OutputStream dest;
    private final long[] positions;
    private final int pages;
    private long position;
    private int written;

    SearchablePdf(OutputStream stream,int count) throws IOException {
        if(count<1||count>20)throw new IOException("Numero di pagine non valido.");
        dest=stream;pages=count;positions=new long[4+count*3];
        ascii("%PDF-1.4\n");
        bytes(new byte[]{37,(byte)226,(byte)227,(byte)207,(byte)211,10});
        object(1,"<< /Type /Catalog /Pages 2 0 R >>");
        StringBuilder children=new StringBuilder();
        for(int p=0;p<count;p++)children.append(4+p*3).append(" 0 R ");
        object(2,"<< /Type /Pages /Count "+count+" /Kids ["+children+"] >>");
        object(3,"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>");
    }

    static final class Line {
        final String text;
        final double left,top,right,bottom,emWidth;
        Line(String text,double left,double top,double right,double bottom,double emWidth){
            this.text=text;this.left=left;this.top=top;this.right=right;this.bottom=bottom;this.emWidth=emWidth;
        }
    }

    static String clean(String s){
        return CONTROLS.matcher(s).replaceAll(" ").trim();
    }
    static String latinDisplay(String s){
        return new String(clean(s).getBytes(LATIN),LATIN);
    }

    void page(byte[] jpeg,int width,int height,List<Line> lines) throws IOException {
        if(written>=pages||width<=0||height<=0||jpeg.length<4||jpeg[0]!=(byte)255||jpeg[1]!=(byte)216)
            throw new IOException("Immagine PDF non valida.");
        int page=4+written*3,img=page+1,content=page+2;
        boolean landscape=width>height;
        int w=landscape?842:595,h=landscape?595:842;
        double scale=Math.min((w-30.0)/width,(h-30.0)/height);
        double iw=width*scale,ih=height*scale,x=(w-iw)/2,y=(h-ih)/2;
        object(page,"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 "+w+" "+h+"] "+
            "/Resources << /XObject << /Im0 "+img+" 0 R >> /Font << /F1 3 0 R >> >> "+
            "/Contents "+content+" 0 R >>");
        stream(img,"/Type /XObject /Subtype /Image /Width "+width+" /Height "+height+
            " /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode ",jpeg);
        StringBuilder draw=new StringBuilder().append("q ").append(n(iw)).append(" 0 0 ").append(n(ih))
            .append(' ').append(n(x)).append(' ').append(n(y)).append(" cm /Im0 Do Q\n");
        for(Line line:lines){
            String text=clean(line.text);
            if(text.isEmpty()||!Double.isFinite(line.left)||!Double.isFinite(line.top)||!Double.isFinite(line.right)||
                !Double.isFinite(line.bottom)||!Double.isFinite(line.emWidth)||line.emWidth<=0)continue;
            double left=clip(line.left,0,width),right=clip(line.right,0,width);
            double top=clip(line.top,0,height),bottom=clip(line.bottom,0,height);
            if(right<=left||bottom<=top)continue;
            double size=Math.max(1,(bottom-top)*scale*.88);
            double baseline=y+(height-bottom)*scale+size*.12;
            double squeeze=clip(100*(right-left)*scale/(size*line.emWidth),10,500);
            byte[] trueText=text.getBytes(StandardCharsets.UTF_16BE);
            draw.append("/Span << /ActualText <FEFF").append(hex(trueText)).append("> >> BDC\nBT /F1 ")
                .append(n(size)).append(" Tf 3 Tr ").append(n(squeeze)).append(" Tz 1 0 0 1 ")
                .append(n(x+left*scale)).append(' ').append(n(baseline)).append(" Tm <")
                .append(hex(text.getBytes(LATIN))).append("> Tj ET\nEMC\n");
        }
        stream(content,"",draw.toString().getBytes(StandardCharsets.US_ASCII));
        written++;
    }

    void finish() throws IOException {
        if(written!=pages)throw new IOException("PDF incompleto.");
        long xref=position;
        ascii("xref\n0 "+positions.length+"\n0000000000 65535 f \n");
        for(int i=1;i<positions.length;i++)ascii(String.format(Locale.ROOT,"%010d 00000 n \n",positions[i]));
        ascii("trailer\n<< /Size "+positions.length+" /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n");
        dest.flush();
    }
    @Override public void close() throws IOException {dest.close();}
    private void start(int id) throws IOException {positions[id]=position;ascii(id+" 0 obj\n");}
    private void object(int id,String value) throws IOException {start(id);ascii(value+"\nendobj\n");}
    private void stream(int id,String attrs,byte[] content) throws IOException {
        start(id);ascii("<< "+attrs+"/Length "+content.length+" >>\nstream\n");bytes(content);ascii("\nendstream\nendobj\n");
    }
    private void bytes(byte[] value) throws IOException {dest.write(value);position+=value.length;}
    private void ascii(String value) throws IOException {bytes(value.getBytes(StandardCharsets.US_ASCII));}
    private static double clip(double value,double min,double max){return Math.max(min,Math.min(max,value));}
    private static String n(double value){return String.format(Locale.ROOT,"%.3f",value);}
    private static String hex(byte[] value){
        char[] result=new char[value.length*2];
        for(int i=0;i<value.length;i++){int b=value[i]&255;result[i*2]=HEX[b>>>4];result[i*2+1]=HEX[b&15];}
        return new String(result);
    }
}
