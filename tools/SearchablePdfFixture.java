package it.cartascan.app;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

public final class SearchablePdfFixture {
    public static void main(String[] args) throws Exception {
        File dir=new File(args[0]);
        try (SearchablePdf searchable=new SearchablePdf(new FileOutputStream(new File(dir,"searchable.pdf")),2);
             SearchablePdf imageOnly=new SearchablePdf(new FileOutputStream(new File(dir,"plain.pdf")),2)) {
            for(int i=1;i<=2;i++){
                int width=i==1?900:1200,height=i==1?1200:900;
                BufferedImage img=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
                Graphics2D g=img.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,width,height);
                g.setColor(Color.BLACK);g.setFont(new Font("SansSerif",Font.PLAIN,40));
                String[] samples=i==1?new String[]{"Prova CartaScan 42","Caff\u00e8 \u2013 citt\u00e0 e 25 \u20ac","Parentesi (A) [B] \\ barra"}:new String[]{"Seconda pagina","Termine verificabile 97"};
                List<SearchablePdf.Line> lines=new ArrayList<>();
                for(int j=0;j<samples.length;j++){
                    int y=110+j*65;String s=samples[j];int dx=g.getFontMetrics().stringWidth(s);
                    g.drawString(s,45,y);
                    lines.add(new SearchablePdf.Line(s,45,y-40,45+dx,y+4,dx/40.0));
                }
                g.dispose();
                ByteArrayOutputStream jpeg=new ByteArrayOutputStream();
                ImageIO.write(img,"jpeg",jpeg);
                searchable.page(jpeg.toByteArray(),width,height,lines);
                imageOnly.page(jpeg.toByteArray(),width,height,List.of());
            }
            searchable.finish();imageOnly.finish();
        }
    }
}
