package it.cartascan.app;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.security.*;
import java.util.*;
import java.util.regex.Pattern;
import javax.crypto.*;
import javax.crypto.spec.*;

/** Versioned, offline CartaScan archive. Streams remain owned by the caller. */
public final class ArchiveBackup {
    private static final byte[] MAGIC = {'C','S','C','A','N','B','0','1'};
    private static final int SALT=16, PREFIX=8, TAG=16, FRAME=64*1024;
    private static final int ROUNDS=600000, MAX_DOCS=2500, MAX_PAGES=20, MAX_INDEX=128*1024, MAX_IMAGE=24*1024*1024;
    private static final long MAX_TOTAL=1024L*1024*1024;
    private static final Charset UTF8=StandardCharsets.UTF_8;
    private static final Pattern IDENT=Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final LinkOption NOFOLLOW=LinkOption.NOFOLLOW_LINKS;
    private static final SecureRandom RNG=new SecureRandom();

    private ArchiveBackup() {}
    public static final class RestoreResult {
        public final int restored, skipped;
        RestoreResult(int restored,int skipped){this.restored=restored;this.skipped=skipped;}
    }
    private static IOException invalid(){return new IOException("Backup CartaScan non valido o incompleto.");}
    private static Path root(File dir) throws IOException {
        Path p=dir.toPath().toAbsolutePath().normalize();
        if(!Files.exists(p,NOFOLLOW))Files.createDirectories(p);
        if(!Files.isDirectory(p,NOFOLLOW))throw new IOException("Archivio CartaScan non disponibile.");
        return p.toRealPath();
    }
    private static void validatePassword(char[] password) throws IOException{
        if(password==null||password.length<12||password.length>128)
            throw new IOException("Usa una frase segreta tra 12 e 128 caratteri.");
    }
    private static void validateId(String value) throws IOException {
        if(!IDENT.matcher(value).matches())throw invalid();
    }
    private static void validateImageName(String value) throws IOException {
        if(value.length()!=40||!value.endsWith(".jpg"))throw invalid();
        validateId(value.substring(0,36));
    }
    private static byte[] header() {
        byte[] all=new byte[MAGIC.length+SALT+PREFIX];
        RNG.nextBytes(all);System.arraycopy(MAGIC,0,all,0,MAGIC.length);
        return all;
    }
    private static SecretKeySpec key(byte[] head,char[] password) throws IOException{
        PBEKeySpec spec=new PBEKeySpec(password,Arrays.copyOfRange(head,MAGIC.length,MAGIC.length+SALT),ROUNDS,256);
        byte[] derived=null;
        try{
            derived=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return new SecretKeySpec(derived,"AES");
        }catch(GeneralSecurityException ex){throw new IOException("Cifratura non disponibile su questo dispositivo.",ex);}
        finally{spec.clearPassword();if(derived!=null)Arrays.fill(derived,(byte)0);}
    }
    private static byte[] block(int mode,SecretKeySpec key,byte[] head,int counter,int plainLength,byte[] data,int len) throws IOException{
        byte[] nonce=ByteBuffer.allocate(12).put(head,MAGIC.length+SALT,PREFIX).putInt(counter).array();
        try{
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode,key,new GCMParameterSpec(TAG*8,nonce));
            c.updateAAD(head);
            c.updateAAD(ByteBuffer.allocate(8).putInt(counter).putInt(plainLength).array());
            return c.doFinal(data,0,len);
        }catch(AEADBadTagException ex){throw new IOException("Frase segreta errata oppure backup alterato.",ex);}
        catch(GeneralSecurityException ex){throw new IOException("Backup non leggibile.",ex);}
    }
    private static final class Encrypt extends OutputStream {
        final DataOutputStream raw;
        final byte[] head,data=new byte[FRAME];
        final SecretKeySpec key;
        int used,counter;
        Encrypt(OutputStream dest,byte[] h,SecretKeySpec k){raw=new DataOutputStream(dest);head=h;key=k;}
        @Override public void write(int val)throws IOException{
            data[used++]=(byte)val;if(used==data.length)emit();
        }
        @Override public void write(byte[] b,int at,int len)throws IOException{
            while(len>0){
                int copy=Math.min(len,data.length-used);
                System.arraycopy(b,at,data,used,copy);len-=copy;at+=copy;used+=copy;
                if(used==data.length)emit();
            }
        }
        private void emit()throws IOException{
            byte[] encrypted=block(Cipher.ENCRYPT_MODE,key,head,counter++,used,data,used);
            raw.writeInt(used);raw.write(encrypted);used=0;
        }
        void finish()throws IOException{
            if(used>0)emit();emit();raw.flush();
        }
    }
    private static final class Decrypt extends InputStream {
        final DataInputStream raw;
        final byte[] head;
        final SecretKeySpec key;
        byte[] data=new byte[0];
        int at,counter;
        long total;
        boolean ended;
        Decrypt(DataInputStream src,byte[] h,SecretKeySpec k){raw=src;head=h;key=k;}
        private boolean more()throws IOException{
            if(at<data.length)return true;
            if(ended)return false;
            if(++counter>(MAX_TOTAL/FRAME)+MAX_DOCS+1024)throw invalid();
            int len=raw.readInt();
            if(len<0||len>FRAME||total+len>MAX_TOTAL)throw invalid();
            byte[] ciphertext=new byte[len+TAG];raw.readFully(ciphertext);
            data=block(Cipher.DECRYPT_MODE,key,head,counter-1,len,ciphertext,ciphertext.length);
            at=0;total+=len;
            if(len==0){
                if(raw.read()!=-1)throw invalid();
                ended=true;return false;
            }
            return true;
        }
        @Override public int read()throws IOException{return more()?data[at++]&255:-1;}
        @Override public int read(byte[] b,int off,int len)throws IOException{
            if(len==0)return 0;if(!more())return -1;
            int n=Math.min(len,data.length-at);
            System.arraycopy(data,at,b,off,n);at+=n;return n;
        }
    }
    private static byte[] boundedIndex(Path index)throws IOException{
        if(!Files.isRegularFile(index,NOFOLLOW))throw invalid();
        try(InputStream in=Files.newInputStream(index);ByteArrayOutputStream data=new ByteArrayOutputStream()){
            byte[] buf=new byte[8192];int count;
            while((count=in.read(buf))!=-1){
                if(data.size()+count>MAX_INDEX)throw invalid();
                data.write(buf,0,count);
            }
            return data.toByteArray();
        }
    }
    private static List<String> parseIndex(byte[] index) throws IOException{
        if(index.length==0||index.length>MAX_INDEX)throw invalid();
        String text=UTF8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(index)).toString();
        Object metadata=new Json(text).read();
        if(!(metadata instanceof Map))throw invalid();
        Map<?,?> file=(Map<?,?>)metadata;
        Object folder=file.get("folder");
        if(folder!=null&&(!(folder instanceof String)||((String)folder).length()>1024))throw invalid();
        if(!(file.get("name") instanceof String)||((String)file.get("name")).trim().isEmpty()||
            ((String)file.get("name")).length()>1024||!(file.get("pages") instanceof List))throw invalid();
        List<?> pages=(List<?>)file.get("pages");
        if(pages.isEmpty()||pages.size()>MAX_PAGES)throw invalid();
        List<String> result=new ArrayList<>(pages.size());
        for(Object page:pages){
            if(!(page instanceof Map))throw invalid();
            Map<?,?> row=(Map<?,?>)page;Object name=row.get("file"),turn=row.get("turn");
            if(!(name instanceof String)||!(turn instanceof NumberToken))throw invalid();
            if(!Arrays.asList("0","90","180","270").contains(((NumberToken)turn).token))throw invalid();
            String filename=(String)name;validateImageName(filename);
            if(result.contains(filename))throw invalid();
            result.add(filename);
        }
        return result;
    }
    private static final class NumberToken {
        final String token; NumberToken(String value){token=value;}
    }
    /** Small bounded JSON reader; retains the original UTF-8 bytes for copy/export. */
    private static final class Json {
        final String s; int p;
        Json(String text){s=text;}
        IOException error(){return invalid();}
        void whitespace(){
            while(p<s.length()){
                char c=s.charAt(p);if(c!=' '&&c!='\n'&&c!='\r'&&c!='\t')break;p++;
            }
        }
        Object read()throws IOException{
            Object v=value(0);whitespace();if(p!=s.length())throw error();return v;
        }
        boolean take(char c){whitespace();if(p<s.length()&&s.charAt(p)==c){p++;return true;}return false;}
        Object value(int depth)throws IOException{
            whitespace();if(p>=s.length()||depth>30)throw error();char c=s.charAt(p);
            if(c=='{'){
                p++;Map<String,Object> m=new LinkedHashMap<>();
                if(take('}'))return m;
                do{
                    String k=string();if(!take(':')||m.containsKey(k))throw error();
                    m.put(k,value(depth+1));
                }while(take(','));
                if(!take('}'))throw error();return m;
            }
            if(c=='['){
                p++;List<Object> a=new ArrayList<>();if(take(']'))return a;
                do{a.add(value(depth+1));}while(take(','));
                if(!take(']'))throw error();return a;
            }
            if(c=='"')return string();
            if(s.startsWith("true",p)){p+=4;return Boolean.TRUE;}
            if(s.startsWith("false",p)){p+=5;return Boolean.FALSE;}
            if(s.startsWith("null",p)){p+=4;return null;}
            int start=p;
            if(c=='-')p++;
            if(p<s.length()&&s.charAt(p)=='0')p++;else digits();
            if(p<s.length()&&s.charAt(p)=='.'){p++;digits();}
            if(p<s.length()&&(s.charAt(p)=='e'||s.charAt(p)=='E')){
                p++;if(p<s.length()&&(s.charAt(p)=='+'||s.charAt(p)=='-'))p++;
                digits();
            }
            return new NumberToken(s.substring(start,p));
        }
        void digits()throws IOException{
            int start=p;
            while(p<s.length()&&s.charAt(p)>='0'&&s.charAt(p)<='9')p++;
            if(p==start)throw error();
        }
        String string()throws IOException{
            if(!take('"'))throw error();
            StringBuilder b=new StringBuilder();
            while(p<s.length()){
                char c=s.charAt(p++);if(c=='"')return b.toString();
                if(c<' ')throw error();
                if(c!='\\'){b.append(c);continue;}
                if(p>=s.length())throw error();char x=s.charAt(p++);
                switch(x){
                    case '"':case '/':case '\\': b.append(x);break;
                    case 'b': b.append('\b');break;case 'f': b.append('\f');break;
                    case 'n': b.append('\n');break;case 'r': b.append('\r');break;case 't': b.append('\t');break;
                    case 'u':
                        if(p+4>s.length())throw error();int n=0;
                        for(int i=0;i<4;i++){int v=Character.digit(s.charAt(p++),16);if(v<0)throw error();n=(n<<4)|v;}
                        b.append((char)n);break;
                    default:throw error();
                }
            }
            throw error();
        }
    }
    private static void copyJpeg(InputStream in,OutputStream out,int len)throws IOException{
        if(len<4||len>MAX_IMAGE)throw invalid();
        byte[] buffer=new byte[32*1024];int left=len,prior=0,last=0;
        DataInputStream data=new DataInputStream(in);
        while(left>0){
            int n=Math.min(left,buffer.length);data.readFully(buffer,0,n);
            if(left==len&&((buffer[0]&255)!=255||(buffer[1]&255)!=216))throw invalid();
            if(n>=2)prior=buffer[n-2]&255;else prior=last;
            last=buffer[n-1]&255;left-=n;
            out.write(buffer,0,n);
        }
        if(prior!=255||last!=217)throw invalid();
    }
    private static IOException io(Exception ex){
        return ex instanceof EOFException?invalid():ex instanceof IOException?(IOException)ex:new IOException("Impossibile elaborare il backup.",ex);
    }

    /** Encrypts the current archive, retaining document IDs, metadata, rotations, order and JPGs. */
    public static synchronized int exportArchive(File documentsDir,OutputStream output,char[] password)throws IOException{
        validatePassword(password);Path base=root(documentsDir);
        // Keep only paths here, then read each metadata file once while emitting its record.
        List<Path> docs=new ArrayList<>();
        try(DirectoryStream<Path> children=Files.newDirectoryStream(base)){
            for(Path child:children){
                if(!IDENT.matcher(child.getFileName().toString()).matches()||!Files.isDirectory(child,NOFOLLOW))continue;
                if(!Files.exists(child.resolve("index.json"),NOFOLLOW))continue;
                docs.add(child);if(docs.size()>MAX_DOCS)throw new IOException("Troppi documenti per un singolo backup.");
            }
        }
        Collections.sort(docs);
        byte[] head=header();SecretKeySpec key=key(head,password);
        Encrypt encrypted=new Encrypt(output,head,key);DataOutputStream out=new DataOutputStream(encrypted);
        output.write(head);out.writeInt(docs.size());
        long sum=4;
        for(Path directory:docs){
            Path index=directory.resolve("index.json");
            byte[] bytes=boundedIndex(index);
            List<String> names=parseIndex(bytes);
            sum+=36+8+4+bytes.length;
            if(sum>MAX_TOTAL)throw new IOException("Backup oltre il limite di 1 GB.");
            out.write(directory.getFileName().toString().getBytes(StandardCharsets.US_ASCII));
            out.writeLong(Files.getLastModifiedTime(index,NOFOLLOW).toMillis());
            out.writeInt(bytes.length);out.write(bytes);
            for(String name:names){
                Path image=directory.resolve(name);
                if(!Files.isRegularFile(image,NOFOLLOW))throw invalid();
                long length=Files.size(image);
                if(length>MAX_IMAGE||length<4)throw invalid();
                sum+=4+length;
                if(sum>MAX_TOTAL)throw new IOException("Backup oltre il limite di 1 GB.");
                out.writeInt((int)length);
                try(InputStream in=Files.newInputStream(image)){
                    copyJpeg(in,out,(int)length);
                    if(in.read()!=-1)throw invalid();
                }
            }
        }
        encrypted.finish();
        return docs.size();
    }

    /** Merges non-overwriting. No documents become visible before all frames and the EOF are authenticated. */
    public static synchronized RestoreResult restoreArchive(File documentsDir,InputStream input,char[] password)throws IOException{
        validatePassword(password);Path base=root(documentsDir);
        DataInputStream raw=new DataInputStream(input);
        byte[] head=new byte[MAGIC.length+SALT+PREFIX];
        try{raw.readFully(head);}catch(EOFException ex){throw invalid();}
        if(!Arrays.equals(MAGIC,Arrays.copyOf(head,MAGIC.length)))throw invalid();
        DataInputStream in=new DataInputStream(new Decrypt(raw,head,key(head,password)));
        Path staging=null;
        List<Path> ready=new ArrayList<>();
        List<Path> moved=new ArrayList<>();
        try{
            int count=in.readInt();if(count<0||count>MAX_DOCS)throw invalid();
            staging=Files.createTempDirectory(base,".restore-");
            Set<String> seen=new HashSet<>();
            for(int i=0;i<count;i++){
                byte[] chars=new byte[36];in.readFully(chars);
                String id=new String(chars,StandardCharsets.US_ASCII);validateId(id);
                if(!seen.add(id))throw invalid();
                long modified=in.readLong();
                int indexLen=in.readInt();
                if(indexLen<=0||indexLen>MAX_INDEX)throw invalid();
                byte[] index=new byte[indexLen];in.readFully(index);
                List<String> images=parseIndex(index);
                Path dir=Files.createDirectory(staging.resolve(id));
                for(String image:images){
                    int len=in.readInt();
                    try(OutputStream target=Files.newOutputStream(dir.resolve(image),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)){
                        copyJpeg(in,target,len);
                    }
                }
                Path indexFile=dir.resolve("index.json");
                Files.write(indexFile,index,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
                if(modified>0&&modified<System.currentTimeMillis()+86400000L)
                    Files.setLastModifiedTime(indexFile,FileTime.fromMillis(modified));
                ready.add(dir);
            }
            if(in.read()!=-1)throw invalid();
            int skipped=0;
            for(Path dir:ready){
                Path target=base.resolve(dir.getFileName());
                if(Files.exists(target,NOFOLLOW)){skipped++;continue;}
                // Intentionally no ATOMIC_MOVE (providers may replace on atomic moves) and no REPLACE_EXISTING.
                try{Files.move(dir,target);moved.add(target);}
                catch(FileAlreadyExistsException ex){skipped++;}
            }
            return new RestoreResult(moved.size(),skipped);
        }catch(IOException|RuntimeException ex){
            IOException failure=io(ex);
            if(staging!=null)for(int j=moved.size()-1;j>=0;j--){
                Path d=moved.get(j);
                try{Files.move(d,staging.resolve(d.getFileName()));}
                catch(IOException rollback){failure.addSuppressed(rollback);}
            }
            throw failure;
        }finally{
            if(staging!=null)try{deleteTree(staging);}catch(IOException ignored){}
        }
    }
    private static void deleteTree(Path path)throws IOException{
        if(Files.isDirectory(path,NOFOLLOW))try(DirectoryStream<Path> contents=Files.newDirectoryStream(path)){
            for(Path child:contents)deleteTree(child);
        }
        Files.deleteIfExists(path);
    }
}
