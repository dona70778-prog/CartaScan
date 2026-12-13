package it.cartascan.app;

import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;

public final class ArchiveBackupFixture {
    private static final char[] PASSWORD="carta-finta-passphrase".toCharArray();
    private static final String A="b953842f-3c8b-43f3-a027-8418cdb785f4";
    private static final String B="86e6f183-d8e9-4c62-9fe1-266c4f430a1e";
    private static final String J1="3c8413a4-07a1-4108-ab54-4221257ef90c.jpg";
    private static final String J2="08f0de29-29e7-4e16-ad34-62d936be704e.jpg";
    private static final long DATE=1699999998000L;
    private static final byte[] jpg=fakeJpeg();

    public static void main(String[] args)throws Exception{
        Path work=Files.createTempDirectory("carta-archive-fixture-");
        try{
            Path source=Files.createDirectory(work.resolve("source"));
            byte[] alpha=index("Documento fittizio — àèü",J1,J2);
            byte[] bravo=index("Altra prova",J2);
            make(source,A,alpha,J1,J2);make(source,B,bravo,J2);
            Files.writeString(source.resolve(A).resolve("not-for-backup.txt"),"private excluded fixture");
            byte[] backup=export(source);
            assertTrue(backup.length>128*1024,"must span multiple authenticated frames");
            assertTrue(!Arrays.equals(backup,export(source)),"fresh salt/nonce");
            assertTrue(!new String(backup,StandardCharsets.ISO_8859_1).contains("Documento fittizio"),"no plaintext title");
            Path target=work.resolve("target");
            ArchiveBackup.RestoreResult first=restore(target,backup,PASSWORD);
            assertTrue(first.restored==2&&first.skipped==0,"restore two");
            assertTrue(Arrays.equals(alpha,Files.readAllBytes(target.resolve(A).resolve("index.json"))),"metadata, UTF-8, rotation and order");
            assertTrue(Arrays.equals(jpg,Files.readAllBytes(target.resolve(A).resolve(J2))),"JPG untouched");
            assertTrue(Files.getLastModifiedTime(target.resolve(A).resolve("index.json")).toMillis()==DATE,"archive timestamp kept");
            assertTrue(!Files.exists(target.resolve(A).resolve("not-for-backup.txt")),"unexpected files excluded");

            byte[] edited=index("Originale di destinazione",J2);
            Files.write(target.resolve(B).resolve("index.json"),edited);
            ArchiveBackup.RestoreResult second=restore(target,backup,PASSWORD);
            assertTrue(second.skipped==2&&second.restored==0,"skip both");
            assertTrue(Arrays.equals(edited,Files.readAllBytes(target.resolve(B).resolve("index.json"))),"never overwrite");

            assertRejected(work,"wrong-pass",backup,"frase-sbagliata-1234".toCharArray());
            byte[] tamper=backup.clone();tamper[tamper.length-2]^=1;
            assertRejected(work,"invalid-final-tag",tamper,PASSWORD);
            byte[] truncated=Arrays.copyOf(backup,backup.length-20);
            assertRejected(work,"truncated",truncated,PASSWORD);
            byte[] tail=Arrays.copyOf(backup,backup.length+1);
            assertRejected(work,"extra-data",tail,PASSWORD);
            assertRejected(work,"traversal-id",forge(o->{o.writeInt(1);o.write(("../outside-"+" ".repeat(36)).substring(0,36).getBytes(StandardCharsets.US_ASCII));}),PASSWORD);
            byte[] traversal=index("Tentativo","../outside.jpg");
            assertRejected(work,"traversal-index",forge(o->{o.writeInt(1);record(o,A,traversal);}),PASSWORD);
            byte[] duplicateImage=index("Immagine duplicata",J1,J1);
            assertRejected(work,"duplicate-image",forge(o->{o.writeInt(1);record(o,A,duplicateImage);}),PASSWORD);
            assertRejected(work,"duplicate-id",forge(o->{o.writeInt(2);record(o,A,bravo);image(o,jpg);record(o,A,bravo);image(o,jpg);}),PASSWORD);
            assertRejected(work,"excessive-index",forge(o->{o.writeInt(1);o.write(A.getBytes(StandardCharsets.US_ASCII));o.writeLong(DATE);o.writeInt(Integer.MAX_VALUE);}),PASSWORD);
            assertRejected(work,"non-jpeg",forge(o->{o.writeInt(1);record(o,A,bravo);image(o,"this is not a jpeg".getBytes(StandardCharsets.US_ASCII));}),PASSWORD);
            System.out.println("PASS: file-level and multi-frame round trip/merge; wrong password, final-tag modification, truncation, appended garbage, traversal, duplicates, size and invalid image rejection.");
        }finally{
            try(java.util.stream.Stream<Path> paths=Files.walk(work)){
                for(Path p:paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new))Files.delete(p);
            }
        }
    }

    private static byte[] index(String name,String... jpgNames){
        StringBuilder json=new StringBuilder("{\"name\":\"").append(name).append("\",\"folder\":\"test riservato\",\"pages\":[");
        for(int i=0;i<jpgNames.length;i++){
            if(i>0)json.append(',');
            json.append("{\"file\":\"").append(jpgNames[i]).append("\",\"turn\":").append(i==0?0:90).append('}');
        }
        return json.append("]}").toString().getBytes(StandardCharsets.UTF_8);
    }
    private static byte[] fakeJpeg(){
        try{
            BufferedImage image=new BufferedImage(600,600,BufferedImage.TYPE_INT_RGB);
            Random rng=new Random(13);
            for(int y=0;y<600;y++)for(int x=0;x<600;x++)image.setRGB(x,y,rng.nextInt(0x1000000));
            ByteArrayOutputStream o=new ByteArrayOutputStream();ImageIO.write(image,"jpg",o);return o.toByteArray();
        }catch(IOException ex){throw new AssertionError(ex);}
    }
    private static void make(Path source,String id,byte[] meta,String... images)throws IOException{
        Path doc=Files.createDirectory(source.resolve(id));
        Path index=doc.resolve("index.json");Files.write(index,meta);Files.setLastModifiedTime(index,FileTime.fromMillis(DATE));
        for(String name:images)Files.write(doc.resolve(name),jpg);
    }
    private static void assertTrue(boolean test,String what){if(!test)throw new AssertionError(what);}
    private static byte[] export(Path source)throws IOException{
        ByteArrayOutputStream o=new ByteArrayOutputStream();
        assertTrue(ArchiveBackup.exportArchive(source.toFile(),o,PASSWORD)==2,"selected records");
        return o.toByteArray();
    }
    private static ArchiveBackup.RestoreResult restore(Path path,byte[] bytes,char[] password)throws IOException{
        return ArchiveBackup.restoreArchive(path.toFile(),new ByteArrayInputStream(bytes),password);
    }
    private static void assertRejected(Path work,String name,byte[] bytes,char[] password)throws IOException{
        Path target=work.resolve(name);
        try{restore(target,bytes,password);throw new AssertionError("Malformed backup accepted: "+name);}
        catch(IOException expected){}
        if(Files.exists(target))try(DirectoryStream<Path> paths=Files.newDirectoryStream(target)){
            assertTrue(!paths.iterator().hasNext(),"staging payload leaked: "+name);
        }
    }
    private static void record(DataOutputStream o,String id,byte[] metadata)throws IOException{
        o.write(id.getBytes(StandardCharsets.US_ASCII));o.writeLong(DATE);o.writeInt(metadata.length);o.write(metadata);
    }
    private static void image(DataOutputStream o,byte[] data)throws IOException{o.writeInt(data.length);o.write(data);}
    private interface Plain {void write(DataOutputStream o)throws IOException;}
    private static byte[] forge(Plain write)throws Exception{
        // Synthesize authenticated malformed input without a production seam.
        Method headers=ArchiveBackup.class.getDeclaredMethod("header");headers.setAccessible(true);
        Method derive=ArchiveBackup.class.getDeclaredMethod("key",byte[].class,char[].class);derive.setAccessible(true);
        byte[] head=(byte[])headers.invoke(null);
        SecretKeySpec key=(SecretKeySpec)derive.invoke(null,head,PASSWORD);
        Class<?> clazz=Class.forName("it.cartascan.app.ArchiveBackup$Encrypt");
        Constructor<?> c=clazz.getDeclaredConstructor(OutputStream.class,byte[].class,SecretKeySpec.class);c.setAccessible(true);
        ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(head);
        OutputStream encrypted=(OutputStream)c.newInstance(out,head,key);
        write.write(new DataOutputStream(encrypted));
        Method finish=clazz.getDeclaredMethod("finish");finish.setAccessible(true);finish.invoke(encrypted);
        return out.toByteArray();
    }
}
